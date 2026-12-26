package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.made;
import static docvault.service.vault.VaultCall.postBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.db.RowLocks;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A person who lost the vault code during the set-up starts again with an empty vault. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-11", "NFR-10"})
class VaultRestartTest {

    private static final String RESTART = "{\"restart\": true}";

    private static final long LONG_SECONDS = 30;

    private static final String VAULT = "SELECT id || ' ' || state FROM vault.vault";

    private static UnlockUsers users;

    @Inject OpenVaults vaults;
    @Inject NewMethodRows rows;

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

    /** The code is ACTIVE, the recovery key is ENROLLED, and the vault is open. */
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

    @Test
    void nothingOfTheOldVaultIsLeft() throws Exception {
        assertTrue(AllRows.text().contains(rowOf(old)));
        assertTrue(vaults.openNow().contains(old));

        HttpResponse<String> answer = postBy(user.browser.browser(), RESTART);

        String id = made(answer).getString("id");
        assertNotEquals(old.value().toString(), id);
        assertEquals(List.of(id + " SETUP"), user.texts(VAULT));
        assertFalse(AllRows.text().contains(rowOf(old)));
        assertFalse(vaults.openNow().contains(old));
        assertEquals(1, UnlockCall.vaultCookies(answer).size());
        assertTrue(UnlockCall.vaultCookies(answer).getFirst().contains("Max-Age=0"));
        assertEquals(
                List.of("VAULT_LOCKED", "METHOD_REMOVED", "METHOD_REMOVED", "VAULT_CREATED"),
                user.accessLog().stream().skip(3).toList());
    }

    /** The old cookie of the browser is of no use, and the old code does not open the new vault. */
    @Test
    void theNewVaultGoesThroughTheWholeSetUp() throws Exception {
        UnlockCall browser = user.browser;
        String id = made(postBy(browser.browser(), RESTART)).getString("id");
        assertRefused(
                423,
                "vault_locked",
                browser.browser().get("/api/test-needs/session/" + old.value()));
        String newCode = "TEST-unlock-key-of-32-bytes-0003";

        for (MethodKind kind : MethodKind.values()) {
            String key = kind == MethodKind.VAULT_CODE ? newCode : TestKeys.RECOVERY_KEY;
            String method = browser.addMethod(kind);
            ReplaceCall.assertDone(browser.enrol(kind, method, key));
            ReplaceCall.assertDone(browser.test(kind, method, key));
        }

        assertEquals(List.of(id + " ACTIVE"), user.texts(VAULT));
        assertEquals(204, browser.lock().statusCode());
        assertRefused(
                422, "unlock_failed", browser.unlock(MethodKind.VAULT_CODE, TestKeys.CODE_KEY));
        ReplaceCall.assertDone(browser.keepCookie(browser.unlock(MethodKind.VAULT_CODE, newCode)));
    }

    @Test
    void anActiveVaultStaysAsItIsAndOpen() throws Exception {
        UnlockCall browser = user.browser;
        ReplaceCall.assertDone(
                browser.test(MethodKind.RECOVERY_KEY, setUp.paper(), TestKeys.RECOVERY_KEY));
        List<String> before = setUp.state();
        List<String> log = user.accessLog();

        HttpResponse<String> answer = postBy(browser.browser(), RESTART);

        assertRefused(409, "vault_exists", answer);
        assertEquals(List.of(), UnlockCall.vaultCookies(answer));
        assertEquals(before, setUp.state());
        assertEquals(log, user.accessLog());
        assertEquals("OPEN", browser.browser().me().getString("appState"));
    }

    @Test
    void theVaultOfAnotherUserIsNotTouched() throws Exception {
        ReplaceCall other = ReplaceCall.setUp(users);
        List<String> before = other.state();
        List<String> log = other.user().accessLog();

        made(postBy(user.browser.browser(), RESTART));

        assertEquals(before, other.state());
        assertEquals(log, other.user().accessLog());
        assertTrue(vaults.openNow().contains(other.user().vault().id()));
    }

    /** A lost answer comes again after the person went on. */
    @Test
    void theSameRequestAgainKeepsTheNewVaultAndItsCookie() throws Exception {
        UnlockCall browser = user.browser;
        String key = UUID.randomUUID().toString();
        String id = made(postBy(browser.browser(), RESTART, key)).getString("id");
        String method = browser.addMethod(MethodKind.VAULT_CODE);
        ReplaceCall.assertDone(browser.enrol(MethodKind.VAULT_CODE, method, TestKeys.CODE_KEY));

        HttpResponse<String> again = postBy(browser.browser(), RESTART, key);

        assertEquals(id, made(again).getString("id"));
        assertEquals(List.of(), UnlockCall.vaultCookies(again));
        assertEquals(1, user.sessions());
    }

    /** The test holds the row of the vault. The restart waits, and then the vault is ACTIVE. */
    @Test
    void aRestartDuringTheLastTestLeavesTheActiveVault() throws Exception {
        UnlockCall browser = user.browser;
        String check = startedTest();
        FutureTask<HttpResponse<String>> restart =
                new FutureTask<>(() -> postBy(browser.browser(), RESTART));

        ReplaceCall.assertDone(
                together(
                        () -> browser.send(check, TestKeys.RECOVERY_KEY),
                        () -> Thread.ofVirtual().start(restart)));

        assertRefused(409, "vault_exists", restart.get(LONG_SECONDS, TimeUnit.SECONDS));
        assertEquals(List.of(old.value() + " ACTIVE"), user.texts(VAULT));
        assertEquals("OPEN", browser.browser().me().getString("appState"));
    }

    /** The restart holds the row, so the test finds no vault or no session after it. */
    @Test
    void aTestDuringTheRestartFindsNoVault() throws Exception {
        UnlockCall browser = user.browser;
        String check = startedTest();
        FutureTask<HttpResponse<String>> test =
                new FutureTask<>(() -> browser.send(check, TestKeys.RECOVERY_KEY));

        String id =
                made(together(
                                () -> postBy(browser.browser(), RESTART),
                                () -> Thread.ofVirtual().start(test)))
                        .getString("id");

        int status = test.get(LONG_SECONDS, TimeUnit.SECONDS).statusCode();
        assertTrue(List.of(404, 423).contains(status), "the test found a vault: " + status);
        assertEquals(List.of(id + " SETUP"), user.texts(VAULT));
    }

    @Test
    void ofTwoRestartsAtTheSameTimeOneMakesTheVault() throws Exception {
        UnlockCall browser = user.browser;
        FutureTask<HttpResponse<String>> second =
                new FutureTask<>(() -> postBy(browser.browser(), RESTART));

        String id =
                made(together(
                                () -> postBy(browser.browser(), RESTART),
                                () -> {
                                    Thread.ofVirtual().start(second);
                                    until(() -> RowLocks.waiting() > 1);
                                }))
                        .getString("id");

        assertRefused(409, "vault_exists", second.get(LONG_SECONDS, TimeUnit.SECONDS));
        assertEquals(List.of(id + " SETUP"), user.texts(VAULT));
    }

    /** The request for a new key has checked the old vault, and then the restart is complete. */
    @Test
    void aRequestThatCheckedTheOldVaultDoesNotGetTheNewOne() {
        ErrorCode code =
                vaults.withVault(
                        old,
                        (tx, checked, open) -> {
                            restartInAnotherThread();
                            return assertThrows(Refusal.class, () -> rows.lock(tx, checked)).code();
                        });

        assertEquals(ErrorCode.NOT_FOUND, code);
        assertNotEquals(old, user.vault().id());
    }

    /** The set-up is not at its end, so a tested code goes away too (docs/spec/08, page P02). */
    @Test
    void aTestedCodeGoesWithTheOldVault() throws Exception {
        User other = users.addWithNewVault();
        UnlockCall browser = other.browser;
        MethodKind kind = MethodKind.VAULT_CODE;
        String code = browser.addMethod(kind);
        ReplaceCall.assertDone(browser.enrol(kind, code, TestKeys.CODE_KEY));
        ReplaceCall.assertDone(browser.test(kind, code, TestKeys.CODE_KEY));

        String id = made(postBy(browser.browser(), RESTART)).getString("id");

        assertEquals(List.of(id + " SETUP"), other.texts(VAULT));
        assertEquals(List.of(), other.texts("SELECT id::text FROM vault.unlock_method"));
        assertEquals(0, other.sessions());
        assertRefused(409, "state_conflict", browser.start(CheckPurpose.UNLOCK, kind, null));
    }

    /** Also a browser with a closed vault can start again. The open one hears of it. */
    @Test
    void theOtherBrowserOfTheUserLosesItsSession() throws Exception {
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());

        String id = made(postBy(other.browser(), RESTART)).getString("id");

        assertEquals(0, user.sessions());
        assertFalse(vaults.openNow().contains(old));
        JsonObject seen = VaultCall.read(user.browser.browser());
        assertEquals(id, seen.getString("id"));
        assertEquals(0, seen.getJsonArray("methods").size());
        assertEquals("SETUP", user.browser.browser().me().getString("appState"));
        assertRefused(
                423,
                "vault_locked",
                user.browser.start(CheckPurpose.REPLACE_RECOVERY_KEY, MethodKind.VAULT_CODE, null));
    }

    /** No path makes such a row in SETUP. If one is there, its object in S3 must go first. */
    @Test
    void aStoredObjectStopsTheRestartAndAllStaysAsItWas() throws Exception {
        user.change(
                """
                INSERT INTO vault.stored_object
                       (id, vault_id, object_name, owner_type, owner_id, kind, padded_bytes)
                SELECT gen_random_uuid(), id, gen_random_uuid(), 'upload', gen_random_uuid(),
                       'UPLOAD_FILE', 1
                  FROM vault.vault
                """);
        List<String> before = setUp.state();
        List<String> log = user.accessLog();

        HttpResponse<String> answer = postBy(user.browser.browser(), RESTART);

        assertRefused(500, "internal_error", answer);
        assertEquals(List.of(), UnlockCall.vaultCookies(answer));
        assertEquals(before, setUp.state());
        assertEquals(log, user.accessLog());
        assertTrue(vaults.openNow().contains(old));
        user.change("DELETE FROM vault.stored_object");
        made(postBy(user.browser.browser(), RESTART));
    }

    /** No thread may have two transactions. */
    private void restartInAnotherThread() {
        FutureTask<HttpResponse<String>> restart =
                new FutureTask<>(() -> postBy(user.browser.browser(), RESTART));
        Thread.ofVirtual().start(restart);
        made(UnlockUsers.done(() -> restart.get(LONG_SECONDS, TimeUnit.SECONDS)));
    }

    /** The first request holds the row of the vault and waits for the row of the paper. */
    private HttpResponse<String> together(
            Callable<HttpResponse<String>> first, BetweenCheckAndWrite.Change second)
            throws Exception {
        return new BetweenCheckAndWrite(users, user).make(setUp.paper(), first, second);
    }

    private static void until(Callable<Boolean> done) throws Exception {
        Instant end = Instant.now().plusSeconds(LONG_SECONDS);
        while (!done.call()) {
            assertTrue(Instant.now().isBefore(end), "the second request does not wait");
            Thread.sleep(50);
        }
    }

    private String startedTest() throws Exception {
        return made(user.browser.start(
                        CheckPurpose.TEST_METHOD, MethodKind.RECOVERY_KEY, setUp.paper()))
                .getString("id");
    }

    /** How a row of the vault looks in the text of all rows. */
    private static String rowOf(VaultId id) {
        return "<vault_id>" + id.value() + "</vault_id>";
    }
}
