package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.BetweenCheckAndWrite.Change;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What others change while a key change runs (docs/spec/01, section 16.1). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "FR-17"})
class KeyChangeTogetherTest {

    private static final MethodKind CODE = MethodKind.VAULT_CODE;
    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;
    private static final String EPOCH = "SELECT epoch::text FROM vault.vault";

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
        KeyChangeUsers.switchOn();
        TestPlaces.free(vaults);
    }

    /** The person who changed the key has its other half. The new vault key must not go there. */
    @Test
    void aPublicKeyThatChangesNowStopsTheChange() throws Exception {
        String paper = KeyChangeUsers.method(user, PAPER).getString("id");
        byte[] foreign =
                TestKeys.publicKeyOf(user.vault(), new MethodId(UUID.fromString(paper)), CODE);

        assertRefused(
                500,
                "internal_error",
                replaceDuring(() -> BetweenCheckAndWrite.changeTheKeyOf(paper, foreign)));

        assertEquals(List.of("1"), user.texts(EPOCH));
    }

    @Test
    void aMethodThatGoesNowStopsTheChange() throws Exception {
        String paper = KeyChangeUsers.method(user, PAPER).getString("id");

        assertRefused(
                409,
                "method_list_damaged",
                replaceDuring(() -> BetweenCheckAndWrite.remove(paper)));

        assertEquals(List.of("1"), user.texts(EPOCH));
        assertEquals("SECURITY_ALARM", user.accessLog().getLast());
    }

    /** The lock does not wait. The change finds no session at its end and is rolled back. */
    @Test
    void aLockStopsTheChange() throws Exception {
        HttpResponse<String> answer =
                replaceDuring(() -> assertEquals(204, user.browser.lock().statusCode()));

        assertRefused(423, "vault_locked", answer);
        assertEquals(List.of("1"), user.texts(EPOCH));
        assertEquals(0, user.sessions());
        assertEquals(200, user.unlock().statusCode());
    }

    /** The change waits for the row of the old code, which it removes first. */
    private HttpResponse<String> replaceDuring(Change change) throws Exception {
        String old = KeyChangeUsers.method(user, CODE).getString("id");
        String method = users.enrolled(user, CODE);
        return new BetweenCheckAndWrite(users.users, user)
                .make(old, () -> user.browser.test(CODE, method, KeyChangeUsers.NEW_KEY), change);
    }
}
