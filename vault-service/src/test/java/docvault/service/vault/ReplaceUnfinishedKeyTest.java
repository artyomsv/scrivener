package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.made;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

/** A recovery key that nobody has tested gets a follower, and its paper opens nothing then. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-11", "FR-14", "NFR-09", "NFR-10"})
class ReplaceUnfinishedKeyTest {

    private static final String EPOCHS =
            """
            SELECT 'vault ' || epoch FROM vault.vault
            UNION SELECT 'method ' || epoch FROM vault.unlock_method WHERE epoch IS NOT NULL
            UNION SELECT 'data ' || epoch FROM vault.data_key
            UNION SELECT 'session ' || epoch FROM session.vault_session
            UNION SELECT 'old ' || old_epoch FROM vault.old_vault_key
            ORDER BY 1
            """;

    private static final String CHANGES =
            """
            SELECT concat_ws(' ', new_epoch, kind, state, done_rows, total_rows)
              FROM vault.key_change
            """;

    private static UnlockUsers users;

    @Inject OpenVaults vaults;

    private ReplaceCall call;
    private User user;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void enrolThePaper() throws Exception {
        call = ReplaceCall.setUp(users);
        user = call.user();
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @Test
    void theOldPaperOpensNothingAndTheCodeStillOpensTheVault() throws Exception {
        try (KeyBytes old = call.opened(call.paper(), TestKeys.RECOVERY_KEY)) {
            assertTrue(call.isKeyOfTheVault(old));

            JsonObject paper = made(call.replace(call.check(CheckPurpose.REPLACE_RECOVERY_KEY)));

            assertEquals("UNTESTED", paper.getString("state"));
            assertEquals("TEST-new-paper", paper.getString("label"));
            assertEquals(2, paper.getInteger("keyNumber"));
            assertFalse(call.isKeyOfTheVault(old));
            try (KeyBytes next = call.opened(call.code(), TestKeys.CODE_KEY)) {
                assertFalse(next.isSameAs(old));
                assertTrue(call.isKeyOfTheVault(next));
            }
        }
        assertEquals(List.of("data 2", "method 2", "session 2", "vault 2"), user.texts(EPOCHS));
        assertEquals(List.of("2 RELOCK DONE 1 1"), user.texts(CHANGES));
        assertEquals(
                List.of("METHOD_ADDED", "KEY_CHANGE_STARTED", "METHOD_REMOVED", "KEY_CHANGE_DONE"),
                user.accessLog().stream().skip(2).toList());
    }

    /** Nobody has the paper of the second key, so the third one is also number 2. */
    @Test
    void theNumberStaysAlsoWithoutALabel() throws Exception {
        String second =
                made(call.replace(call.check(CheckPurpose.REPLACE_RECOVERY_KEY))).getString("id");
        JsonObject body = new JsonObject().put("kind", "RECOVERY_KEY").put("replaces", second);

        JsonObject third =
                made(
                        VaultCall.postTo(
                                user.browser.browser(),
                                "/api/vault/methods",
                                body.encode(),
                                UUID.randomUUID().toString()));

        assertEquals(2, third.getInteger("keyNumber"));
        assertFalse(third.containsKey("label"));
        assertEquals(List.of("2 RELOCK DONE 1 1"), user.texts(CHANGES));
    }

    /** The session of this browser goes on, and the set-up ends with the new paper. */
    @Test
    void theSetUpGoesOnWithTheNewPaper() throws Exception {
        UnlockCall browser = user.browser;
        String paper =
                made(call.replace(call.check(CheckPurpose.REPLACE_RECOVERY_KEY))).getString("id");
        assertTrue(VaultCall.read(browser.browser()).encode().contains(ReplaceCall.CODE_LABEL));

        String newKey = "TEST-unlock-key-of-32-bytes-0003";
        ReplaceCall.assertDone(browser.enrol(MethodKind.RECOVERY_KEY, paper, newKey));
        ReplaceCall.assertDone(browser.test(MethodKind.RECOVERY_KEY, paper, newKey));

        assertEquals("OPEN", browser.browser().me().getString("appState"));
        assertEquals(204, browser.lock().statusCode());
        assertRefused(
                422,
                "unlock_failed",
                browser.unlock(MethodKind.RECOVERY_KEY, TestKeys.RECOVERY_KEY));
        ReplaceCall.assertDone(browser.keepCookie(browser.unlock(MethodKind.RECOVERY_KEY, newKey)));
        assertTrue(VaultCall.read(browser.browser()).encode().contains(ReplaceCall.CODE_LABEL));
        assertEquals(204, browser.lock().statusCode());
        ReplaceCall.assertDone(browser.keepCookie(user.unlock()));
    }

    @Test
    void withoutThePassedCheckNothingChanges() throws Exception {
        String waiting = call.started(CheckPurpose.REPLACE_RECOVERY_KEY, MethodKind.VAULT_CODE);
        String other = call.check(CheckPurpose.REPLACE_VAULT_CODE);
        List<String> before = call.state();

        for (String check :
                Stream.of(waiting, other, UUID.randomUUID().toString(), "TEST-check").toList()) {
            assertRefused(403, "fresh_check_required", call.replace(check));
        }
        assertRefused(403, "fresh_check_required", call.replace(null));

        assertEquals(before, call.state());
    }

    @Test
    void aClosedVaultChangesNothing() throws Exception {
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        assertEquals(204, user.browser.lock().statusCode());
        List<String> before = call.state();

        assertRefused(423, "vault_locked", call.replace(check));

        assertEquals(before, call.state());
    }

    /** The check can be used again, because the action did not happen. */
    @Test
    void theMethodOfAnotherUserIsTheSameAsNone() throws Exception {
        ReplaceCall other = ReplaceCall.setUp(users);
        List<String> ofOther = other.state();
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        List<String> before = call.state();
        String key = UUID.randomUUID().toString();

        for (String id : List.of(other.paper(), UUID.randomUUID().toString())) {
            assertRefused(404, "not_found", call.replace(id, check, key));
        }
        assertRefused(403, "fresh_check_required", other.replace(check));

        assertEquals(before, call.state());
        assertEquals(ofOther, other.state());
        made(call.replace(check));
        assertEquals(ofOther, other.state());
    }

    @Test
    void theOtherBrowserOfTheUserMustUnlockAgain() throws Exception {
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());
        ReplaceCall.assertDone(
                other.keepCookie(other.unlock(MethodKind.VAULT_CODE, TestKeys.CODE_KEY)));
        assertEquals(2, user.sessions());

        made(call.replace(call.check(CheckPurpose.REPLACE_RECOVERY_KEY)));

        assertEquals(1, user.sessions());
        assertFalse(VaultCall.read(other.browser()).encode().contains(ReplaceCall.CODE_LABEL));
        assertEquals("VAULT_LOCKED", user.accessLog().getLast());
        ReplaceCall.assertDone(
                other.keepCookie(other.unlock(MethodKind.VAULT_CODE, TestKeys.CODE_KEY)));
    }

    /** One data key does not open, so the change stops after most of its writes. */
    @Test
    void aFaultInTheMiddleLeavesTheOldStateComplete() throws Exception {
        user.change(
                """
                INSERT INTO vault.data_key
                  (id, vault_id, record_type, record_id, part, version, epoch, locked_key)
                SELECT gen_random_uuid(), id, 'upload', id, 'content', 1, epoch, '\\x01'
                  FROM vault.vault
                """);
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        List<String> before = call.state();
        List<String> log = user.accessLog();

        assertRefused(500, "internal_error", call.replace(check));

        assertEquals(before, call.state());
        assertEquals(log, user.accessLog());
        user.change("DELETE FROM vault.data_key WHERE record_type = 'upload'");
        made(call.replace(check));
    }

    @Test
    void aChangedListOrARunningChangeStopsIt() throws Exception {
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        user.change(
                """
                INSERT INTO vault.key_change (vault_id, new_epoch, kind, total_rows)
                SELECT id, epoch, 'RELOCK', 1 FROM vault.vault
                """);
        List<String> before = call.state();
        assertRefused(409, "key_change_running", call.replace(check));
        assertEquals(before, call.state());
        user.change("UPDATE vault.key_change SET state = 'DONE', finished_at = now()");

        user.change("UPDATE vault.vault SET method_list_check = sha256('TEST')");
        before = call.state();
        assertRefused(409, "method_list_damaged", call.replace(check));
        assertEquals(before, call.state());
    }

    @Test
    void theSameRequestAgainGivesTheSameMethodAndKeepsTheKey() throws Exception {
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        String key = UUID.randomUUID().toString();
        JsonObject first = made(call.replace(call.paper(), check, key));
        List<String> before = call.state();

        assertEquals(first, made(call.replace(call.paper(), check, key)));

        assertEquals(before, call.state());
    }

    @RepeatedTest(5)
    void ofTwoReplacementsAtTheSameTimeOneIsDone() throws Exception {
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        List<Integer> answers;
        try (ExecutorService both = Executors.newFixedThreadPool(2)) {
            Future<Integer> one = both.submit(() -> call.replace(check).statusCode());
            Future<Integer> two = both.submit(() -> call.replace(check).statusCode());
            answers = Stream.of(one.get(), two.get()).sorted().toList();
        }

        assertEquals(List.of(201, 404), answers);
        assertEquals(List.of("2 RELOCK DONE 1 1"), user.texts(CHANGES));
        assertEquals(2, VaultCall.read(user.browser.browser()).getJsonArray("methods").size());
        assertNotEquals(
                call.paper(),
                user.texts("SELECT id::text FROM vault.unlock_method WHERE state = 'UNTESTED'")
                        .getFirst());
    }
}
