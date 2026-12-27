package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What a key change leaves in the tables and in the access log (docs/spec/01, section 16.1). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-04", "NFR-09"})
class KeyChangeTracesTest {

    private static final String TAKE_AWAY =
            "UPDATE vault.unlock_method SET locked_content = NULL WHERE kind = 'RECOVERY_KEY'";

    private static final String SESSIONS = "SELECT id::text FROM session.vault_session";

    private static final String LOCKED =
            """
            SELECT concat_ws(' ', reason, session_id) FROM audit.access_log
             WHERE action = 'VAULT_LOCKED'
               AND log_user_id = (SELECT log_user_id FROM vault.app_user
                                   WHERE sub = current_setting('docvault.sub'))
            """;

    private static KeyChangeUsers users;

    @Inject OpenVaults vaults;

    private User user;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new KeyChangeUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void openAVault() throws Exception {
        user = users.open();
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    /** The old key is only in its own table, and only locked. The new one is nowhere open. */
    @Test
    void noTableHasAnOpenVaultKey() throws Exception {
        byte[] old = vaultKey();
        users.replaceTheCode(user);
        byte[] next = vaultKey();
        assertFalse(Arrays.equals(old, next));

        for (byte[] key : List.of(old, next)) {
            // The bytes stand in the middle of a value, as they would in a real fault.
            user.change(
                    """
                    UPDATE vault.unlock_method SET locked_content = decode('01%s02', 'hex')
                     WHERE kind = 'RECOVERY_KEY'
                    """
                            .formatted(HexFormat.of().formatHex(key)));
            assertTrue(isStored(key), "the search is blind");
            user.change(TAKE_AWAY);

            assertFalse(isStored(key));
        }
    }

    @Test
    void theEndOfAnotherSessionIsInTheAccessLogWithItsReason() throws Exception {
        List<String> own = user.texts(SESSIONS);
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());
        assertEquals(
                200,
                other.keepCookie(other.unlock(MethodKind.VAULT_CODE, TestKeys.CODE_KEY))
                        .statusCode());
        List<String> ended = new ArrayList<>(user.texts(SESSIONS));
        ended.removeAll(own);
        assertEquals(1, ended.size());

        users.replaceTheCode(user);

        assertEquals(own, user.texts(SESSIONS));
        assertEquals(List.of("METHOD_REMOVED " + ended.getFirst()), user.texts(LOCKED));
    }

    private byte[] vaultKey() throws Exception {
        String paper = KeyChangeUsers.method(user, MethodKind.RECOVERY_KEY).getString("id");
        ReplaceCall call = new ReplaceCall(users.users, user, "", paper);
        try (KeyBytes key = call.opened(paper, TestKeys.RECOVERY_KEY)) {
            return key.copy();
        }
    }

    /** As bytes, as hex or as Base64. */
    private static boolean isStored(byte[] key) throws IOException, InterruptedException {
        String rows = AllRows.textWithBytes();
        return rows.toLowerCase(Locale.ROOT).contains(HexFormat.of().formatHex(key))
                || rows.contains(Base64.getEncoder().encodeToString(key));
    }
}
