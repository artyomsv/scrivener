package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.made;
import static docvault.service.vault.VaultCall.postBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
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

/** A restart of the set-up replaces the vault while a request for a new recovery key runs. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-11", "NFR-10"})
class RestartDuringReplaceTest {

    private static final String RESTART = "{\"restart\": true}";

    private static UnlockUsers users;

    @Inject OpenVaults vaults;

    private ReplaceCall setUp;
    private User user;
    private VaultId old;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void makeTheOldVault() throws Exception {
        setUp = ReplaceCall.setUp(users);
        user = setUp.user();
        old = user.vault().id();
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    /** The paper is ENROLLED, so the vault gets a new key ({@link MethodsWithNewKey}). */
    @Test
    void aRequestForANewVaultKeyDoesNotGetTheNewVault() throws Exception {
        assertNotFoundAfterTheRestart(
                setUp.paper(), setUp.check(CheckPurpose.REPLACE_RECOVERY_KEY));
    }

    /** The paper is UNTESTED, so the vault keeps its key ({@link NewMethods}). */
    @Test
    void aRequestForANewMethodDoesNotGetTheNewVault() throws Exception {
        String check = setUp.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        String untested = made(setUp.replace(check)).getString("id");

        assertNotFoundAfterTheRestart(untested, null);
    }

    /** The restart is complete after the request has checked its vault and before it locks one. */
    private void assertNotFoundAfterTheRestart(String paper, String check) throws Exception {
        String key = UUID.randomUUID().toString();

        HttpResponse<String> answer =
                new BetweenCheckAndWrite(users, user)
                        .beforeTheLock(
                                key,
                                () -> setUp.replace(paper, check, key),
                                () -> made(postBy(user.browser.browser(), RESTART)));

        assertRefused(404, "not_found", answer);
        assertNotEquals(old, user.vault().id());
        assertEquals(List.of(), user.texts("SELECT id::text FROM vault.unlock_method"));
    }
}
