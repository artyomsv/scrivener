package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.deletion.DeletionTarget;
import docvault.service.deletion.Deletions;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.VaultDao;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * T-OPS-23: what a person gets at the unlock with an old method, which a restore brought back
 * (docs/spec/01, section 6.2). RestoredMethodTest has the way from the delete list to the task.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-04", "FR-05", "NFR-54"})
class OldMethodUnlockTest {

    private static final MethodKind CODE = MethodKind.VAULT_CODE;
    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;

    private static final String TASKS =
            "SELECT concat_ws(' ', step, state) FROM vault.deletion_task ORDER BY 1";

    private static KeyChangeUsers users;

    @Inject OpenVaults vaults;
    @Inject Deletions deletions;

    private User user;

    @BeforeAll
    static void connect() {
        users = new KeyChangeUsers();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @BeforeEach
    void addAUser() throws Exception {
        user = users.users.add();
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @ParameterizedTest
    @EnumSource(MethodKind.class)
    void anOldMethodIsRefusedWhileTheOtherOneWorks(MethodKind kind) throws Exception {
        MethodKind other = kind == CODE ? PAPER : CODE;
        makeOld(kind);

        user.assertNoSession(422, "unlock_failed", user.browser.unlock(kind, keyOf(kind)));
        assertEquals(List.of("VAULT_UNLOCK_FAILED"), user.accessLog());
        assertEquals(List.of("FAILED"), user.checks());

        open(other);
        assertFalse(user.accessLog().contains("OLD_METHOD_USED"));
        assertEquals("REFUSED", afterRestore(kind));
        assertNull(afterRestore(other));
        assertEquals(List.of("NEW PLANNED"), user.texts(TASKS), "nothing ends it");
    }

    /** The vault is open, and somebody tries the old code for an action. */
    @Test
    void anOldMethodPassesNoFreshCheck() throws Exception {
        makeOld(CODE);
        open(PAPER);
        String code = KeyChangeUsers.method(user, CODE).getString("id");

        String check =
                VaultCall.made(user.browser.start(CheckPurpose.EXPORT, CODE, code)).getString("id");

        assertRefused(422, "unlock_failed", user.browser.send(check, TestKeys.CODE_KEY));
    }

    /** Both were replaced after the backup, and the newer ones are not in it. */
    @Test
    void whenEachMethodIsAnOldOneTheyWorkWithAWord() throws Exception {
        makeOld(CODE);
        makeOld(PAPER);
        assertEquals("PERMITTED", afterRestore(CODE), "also before the unlock");

        List<JsonObject> lines = LogLines.ofRequests(() -> UnlockUsers.done(() -> open(CODE)));
        open(PAPER);

        assertFalse(lines.toString().contains(user.sub), "the log names a user");
        assertEquals(
                2L, user.accessLog().stream().filter("OLD_METHOD_USED"::equals).count());
        assertEquals("PERMITTED", afterRestore(CODE));
        assertEquals("PERMITTED", afterRestore(PAPER));
    }

    /** The new code works, so the other old method is not needed any more. */
    @Test
    void aReplacementEndsOneTaskAndThenTheOtherOldMethodIsRefused() throws Exception {
        makeOld(CODE);
        makeOld(PAPER);
        open(CODE);

        users.replaceTheCode(user);

        assertEquals(
                List.of("LISTED DONE", "NEW PLANNED", "OBJECTS RUNNING"), user.texts(TASKS));
        assertNull(afterRestore(CODE));
        assertEquals("REFUSED", afterRestore(PAPER));
        TestPlaces.free(vaults);
        UnlockCall again = UnlockCall.logIn(user.sub, Instant.now());
        assertRefused(422, "unlock_failed", again.unlock(PAPER, TestKeys.RECOVERY_KEY));
        assertRefused(422, "unlock_failed", again.unlock(CODE, TestKeys.CODE_KEY));
        assertEquals(200, again.unlock(CODE, KeyChangeUsers.NEW_KEY).statusCode());
    }

    @Test
    void theTaskOfAnotherPersonChangesNothing() throws Exception {
        User other = users.users.add();
        makeOld(CODE);

        assertEquals(200, other.unlock().statusCode());
        assertFalse(other.accessLog().contains("OLD_METHOD_USED"));
    }

    private HttpResponse<String> open(MethodKind kind) throws Exception {
        HttpResponse<String> answer = user.browser.unlock(kind, keyOf(kind));
        assertEquals(200, answer.statusCode(), answer::body);
        return user.browser.keepCookie(answer);
    }

    private static String keyOf(MethodKind kind) {
        return kind == CODE ? TestKeys.CODE_KEY : TestKeys.RECOVERY_KEY;
    }

    private String afterRestore(MethodKind kind) throws Exception {
        return KeyChangeUsers.method(user, kind).getString("afterRestore");
    }

    /** As the plan after a restore does it, but with the role of the app. */
    private void makeOld(MethodKind kind) throws Exception {
        UUID method = UUID.fromString(KeyChangeUsers.method(user, kind).getString("id"));
        users.users.connection.asUser(
                user.sub,
                tx -> {
                    deletions.plan(
                            tx,
                            new VaultDao().mine(tx).orElseThrow(),
                            DeletionTarget.UNLOCK_METHOD,
                            method,
                            Duration.ZERO);
                    return true;
                });
    }
}
