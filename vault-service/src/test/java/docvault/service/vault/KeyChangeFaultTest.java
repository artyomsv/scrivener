package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.service.db.AppFaults;
import docvault.service.db.AppFaults.LostCommit;
import docvault.service.db.ChangeSink;
import docvault.service.db.PoolSettings;
import docvault.service.db.Pools;
import docvault.service.db.SignedInUser;
import docvault.service.db.Sql;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Faults of the database during a key change (docs/spec/01, section 16.2, stops C1 to C3). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "FR-17"})
class KeyChangeFaultTest {

    private static final MethodKind CODE = MethodKind.VAULT_CODE;
    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;
    private static final String EPOCH = "SELECT epoch::text FROM vault.vault";

    /** The change writes more than this. A smaller number says that the test plants no fault. */
    private static final int LEAST_WRITES = 12;

    private static final int MOST_WRITES = 60;

    /** All that a key change writes. */
    private static final String ALL =
            """
            SELECT 'vault ' || md5(v::text) FROM vault.vault v
            UNION ALL SELECT 'method ' || md5(m::text) FROM vault.unlock_method m
            UNION ALL SELECT 'key ' || md5(k::text) FROM vault.data_key k
            UNION ALL SELECT 'old ' || md5(o::text) FROM vault.old_vault_key o
            UNION ALL SELECT 'change ' || md5(c::text) FROM vault.key_change c
            ORDER BY 1
            """;

    private static final String LAST_WRITE = "INSERT INTO vault.key_change";
    private static final String LAST_READ = "FROM vault.old_vault_key";
    private static final String OWN_SESSION = "UPDATE session.vault_session SET locked_vault_key";

    /** What the change reads back before its commit, and what is not as it wrote it. */
    enum Different {
        VAULT(LAST_WRITE, "UPDATE vault.vault SET state = 'SETUP'"),
        CHECK_VALUE(
                LAST_WRITE,
                "UPDATE vault.vault SET method_list_check = decode(repeat('00', 32), 'hex')"),
        SEALED_KEY(
                LAST_WRITE,
                """
                UPDATE vault.unlock_method
                   SET sealed_vault_key =
                       set_byte(sealed_vault_key, 40, get_byte(sealed_vault_key, 40) # 1)
                 WHERE kind = 'RECOVERY_KEY'
                """),
        CONTENT(
                LAST_WRITE,
                """
                UPDATE vault.data_key
                   SET locked_key = set_byte(locked_key, 20, get_byte(locked_key, 20) # 1)
                 WHERE record_type = 'vault'
                """),
        OLD_KEY_GONE(LAST_WRITE, "DELETE FROM vault.old_vault_key"),
        OLD_KEY(
                LAST_WRITE,
                """
                DELETE FROM vault.old_vault_key;
                INSERT INTO vault.old_vault_key (vault_id, old_epoch, new_epoch, locked_key)
                SELECT id, epoch - 1, epoch, decode('01' || repeat('00', 60), 'hex')
                  FROM vault.vault
                """),
        SESSION(
                OWN_SESSION,
                """
                UPDATE session.vault_session
                   SET locked_vault_key =
                       set_byte(locked_vault_key, 20, get_byte(locked_vault_key, 20) # 1)
                """);

        private final String write;
        private final String change;

        Different(String write, String change) {
            this.write = write;
            this.change = change;
        }
    }

    private static KeyChangeUsers users;

    @Inject OpenVaults vaults;
    @Inject Sql sql;
    @Inject Pools pools;
    @Inject SignedInUser signedIn;
    @Inject ChangeSink changes;

    private final AppFaults faults = new AppFaults();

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
        QuarkusMock.installMockForInstance(faults.sql(pools, signedIn, changes), sql);
    }

    @AfterEach
    void closeTheVaults() {
        KeyChangeUsers.switchOn();
        TestPlaces.free(vaults);
    }

    /** After each of its writes, one after the other. At last, no fault is left and it works. */
    @Test
    void aFaultAfterEachWriteRollsAllBack() throws Exception {
        String paper = KeyChangeUsers.method(user, PAPER).getString("id");
        assertEquals(200, KeyChangeUsers.name(user, paper, "TEST-paper").statusCode());
        String method = users.enrolled(user, CODE);
        String check =
                VaultCall.made(user.browser.start(CheckPurpose.TEST_METHOD, CODE, method))
                        .getString("id");
        List<String> before = user.texts(ALL);

        int writes = 0;
        faults.failAfter(writes);
        HttpResponse<String> answer = user.browser.send(check, KeyChangeUsers.NEW_KEY);
        while (!faults.wasNotNeeded()) {
            assertRefused(500, "internal_error", answer);
            assertEquals(before, user.texts(ALL), "after " + writes + " writes");
            writes++;
            assertTrue(writes < MOST_WRITES, "the change never works");
            faults.failAfter(writes);
            answer = user.browser.send(check, KeyChangeUsers.NEW_KEY);
        }

        assertEquals(200, answer.statusCode(), answer::body);
        assertTrue(writes >= LEAST_WRITES, "only " + writes + " writes");
        assertEveryMethodOpens(KeyChangeUsers.NEW_KEY);
    }

    /** After the commit, such a vault would be closed for ever. */
    @ParameterizedTest
    @EnumSource(Different.class)
    void aDifferenceBeforeTheCommitRollsAllBack(Different row) throws Exception {
        String method = users.enrolled(user, CODE);
        List<String> before = user.texts(ALL);
        faults.changeAfter(row.write, row.change);

        assertRefused(
                500, "internal_error", user.browser.test(CODE, method, KeyChangeUsers.NEW_KEY));

        assertEquals(before, user.texts(ALL));
        assertEquals(200, user.browser.test(CODE, method, KeyChangeUsers.NEW_KEY).statusCode());
    }

    /**
     * The read-back before it compares only bytes. The secret of the new method is in the request,
     * so its sealed key is opened too.
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aNewMethodThatDoesNotOpenTheNewKeyRollsAllBack(boolean opensAnotherKey) throws Exception {
        String method = users.enrolled(user, CODE);
        List<String> before = user.texts(ALL);
        String sealed = opensAnotherKey ? sealedAnotherKey(method) : "00".repeat(80);
        faults.changeAfter(
                LAST_WRITE,
                LAST_READ,
                """
                UPDATE vault.unlock_method SET sealed_vault_key = decode('%s', 'hex')
                 WHERE kind = 'VAULT_CODE'
                """
                        .formatted(sealed));

        assertRefused(
                500, "internal_error", user.browser.test(CODE, method, KeyChangeUsers.NEW_KEY));

        assertEquals(before, user.texts(ALL));
        assertEquals(200, user.browser.test(CODE, method, KeyChangeUsers.NEW_KEY).statusCode());
    }

    /** Sealed as the service does it for the next epoch, but it is not the vault key. */
    private String sealedAnotherKey(String method) {
        String publicKey =
                user.texts(
                                """
                                SELECT encode(public_key, 'hex') FROM vault.unlock_method
                                 WHERE state = 'ENROLLED'
                                """)
                        .getFirst();
        byte[] sealed =
                TestKeys.seal(
                        user.vault(),
                        2,
                        new MethodId(UUID.fromString(method)),
                        HexFormat.of().parseHex(publicKey),
                        KeyBytes.random().copy());
        return HexFormat.of().formatHex(sealed);
    }

    /** It has tested the old key, and the change ends before it writes its session. */
    @Test
    void anUnlockDuringTheChangeGetsNoSession() throws Exception {
        String method = users.enrolled(user, CODE);
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());
        List<Integer> change = new ArrayList<>();
        faults.afterTheCommitOf(
                "FROM vault.old_vault_key",
                () ->
                        change.add(
                                UnlockUsers.done(() ->
                                                user.browser.test(
                                                        CODE, method, KeyChangeUsers.NEW_KEY))
                                        .statusCode()));

        HttpResponse<String> answer = other.unlock(PAPER, TestKeys.RECOVERY_KEY);

        assertEquals(List.of(200), change);
        assertRefused(423, "vault_locked", answer);
        assertEquals(1, user.sessions());
        assertEquals("OPEN", user.browser.browser().me().getString("appState"));
        assertEquals(200, other.unlock(PAPER, TestKeys.RECOVERY_KEY).statusCode());
    }

    /** Stop C3: nobody knows if the database has the new key. The next request reads it. */
    @ParameterizedTest
    @EnumSource(LostCommit.class)
    void afterAnUnknownCommitTheRightKeyComesFromTheDatabase(LostCommit how) throws Exception {
        String method = users.enrolled(user, CODE);
        faults.loseTheCommit(how);

        assertRefused(
                503,
                "service_unavailable",
                user.browser.test(CODE, method, KeyChangeUsers.NEW_KEY));

        assertFalse(vaults.openNow().contains(user.vault().id()));
        boolean isDone = how == LostCommit.DONE;
        assertEquals(List.of(isDone ? "2" : "1"), user.texts(EPOCH));
        assertEquals("OPEN", user.browser.browser().me().getString("appState"));
        KeyChangeUsers.method(user, PAPER);
        if (!isDone) {
            assertEquals(200, user.browser.test(CODE, method, KeyChangeUsers.NEW_KEY).statusCode());
        }
        assertEveryMethodOpens(KeyChangeUsers.NEW_KEY);
    }

    private void assertEveryMethodOpens(String code) throws Exception {
        TestPlaces.free(vaults);
        UnlockCall again = UnlockCall.logIn(user.sub, Instant.now());
        assertRefused(422, "unlock_failed", again.unlock(CODE, TestKeys.CODE_KEY));
        assertEquals(200, again.unlock(CODE, code).statusCode());
        again = UnlockCall.logIn(user.sub, Instant.now());
        assertEquals(200, again.unlock(PAPER, TestKeys.RECOVERY_KEY).statusCode());
    }
}
