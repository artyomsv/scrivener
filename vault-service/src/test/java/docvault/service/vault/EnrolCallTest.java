package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.made;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

/** ENROL_METHOD during the set-up, with a real login, real keys and the real database. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "FR-17", "NFR-02", "NFR-06"})
class EnrolCallTest {

    private static final MethodKind CODE = MethodKind.VAULT_CODE;
    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;

    private static final String METHODS =
            """
            SELECT concat_ws(' ', kind, state, octet_length(public_key),
                             octet_length(sealed_vault_key), epoch)
              FROM vault.unlock_method ORDER BY kind DESC
            """;

    private static final String LIST_CHECK =
            "SELECT encode(method_list_check, 'hex') FROM vault.vault"
                    + " WHERE method_list_check IS NOT NULL";

    private static UnlockUsers users;

    @Inject OpenVaults vaults;

    private User user;
    private UnlockCall browser;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void makeAVault() throws Exception {
        user = users.addWithNewVault();
        browser = user.browser;
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @Test
    void theFirstMethodMakesTheVaultKeyAndTheSession() throws Exception {
        String code = browser.addMethod(CODE);

        HttpResponse<String> answer = browser.enrol(CODE, code, TestKeys.CODE_KEY);

        assertEquals(200, answer.statusCode(), answer::body);
        JsonObject check = new JsonObject(answer.body());
        assertEquals("USED", check.getString("state"));
        assertEquals(code, check.getString("methodId"));
        assertEquals(1, UnlockCall.vaultCookies(answer).size());
        assertEquals(List.of("VAULT_CODE ENROLLED 32 82 1"), user.texts(METHODS));
        assertEquals(1, user.sessions());
        assertEquals(List.of("USED"), user.checks());
        assertEquals(List.of("VAULT_CREATED", "VAULT_UNLOCKED"), user.accessLog());
        assertTrue(vaults.openNow().contains(user.vault().id()));
        assertTrue(keysOpenTheSameVault(TestKeys.CODE_KEY));
    }

    /** The browser has the session of the first one. The vault key stays the same. */
    @Test
    void theSecondMethodGetsTheSameVaultKey() throws Exception {
        browser.enrol(CODE, browser.addMethod(CODE), TestKeys.CODE_KEY);

        HttpResponse<String> answer =
                browser.enrol(PAPER, browser.addMethod(PAPER), TestKeys.RECOVERY_KEY);

        assertEquals(200, answer.statusCode(), answer::body);
        assertEquals(List.of(), UnlockCall.vaultCookies(answer));
        assertEquals(
                List.of("VAULT_CODE ENROLLED 32 82 1", "RECOVERY_KEY ENROLLED 32 82 1"),
                user.texts(METHODS));
        assertEquals(1, user.sessions());
        assertTrue(keysOpenTheSameVault(TestKeys.CODE_KEY, TestKeys.RECOVERY_KEY));
    }

    /** Else a second browser could make a second vault key. */
    @Test
    void anotherBrowserCannotEnrolTheSecondMethod() throws Exception {
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());
        String paper = browser.addMethod(PAPER);
        String waiting = made(other.start(CheckPurpose.ENROL_METHOD, PAPER, paper)).getString("id");
        browser.enrol(CODE, browser.addMethod(CODE), TestKeys.CODE_KEY);
        List<String> before = user.texts(METHODS);

        assertRefused(423, "vault_locked", other.send(waiting, TestKeys.RECOVERY_KEY));
        assertRefused(423, "vault_locked", other.start(CheckPurpose.ENROL_METHOD, PAPER, paper));

        assertEquals(before, user.texts(METHODS));
        assertEquals(1, user.sessions());
    }

    @Test
    void anotherBodyEnrolsNothingAndTheCheckStillWaits() throws Exception {
        String id = startEnrolment(CODE, browser.addMethod(CODE));
        String key = TestKeys.CODE_KEY;

        for (String body : List.of("", key.substring(1), key + "0")) {
            user.assertNoSession(400, "malformed_request", browser.send(id, body));
        }
        user.assertNoSession(415, "media_type_refused", browser.send(id, key, "application/json"));

        assertEquals(List.of("VAULT_CODE UNTESTED"), user.texts(METHODS));
        assertEquals(List.of(), user.texts(LIST_CHECK));
        assertEquals(200, browser.send(id, key).statusCode());
        assertRefused(409, "state_conflict", browser.send(id, key));
    }

    /** Somebody changed the list in the database. A new method would make it look right again. */
    @Test
    void aChangedListTakesNoNewMethod() throws Exception {
        browser.enrol(CODE, browser.addMethod(CODE), TestKeys.CODE_KEY);
        String paper = browser.addMethod(PAPER);
        user.change(
                "UPDATE vault.unlock_method SET state = 'ACTIVE', tested_at = now()"
                        + " WHERE kind = 'VAULT_CODE'");
        List<String> before = user.texts(METHODS);
        List<String> listCheck = user.texts(LIST_CHECK);

        assertDamaged(() -> browser.enrol(PAPER, paper, TestKeys.RECOVERY_KEY));

        assertEquals(before, user.texts(METHODS));
        assertEquals(listCheck, user.texts(LIST_CHECK));
    }

    /** The vault had a key, so a new one would lock out its owner. */
    @Test
    void aRemovedMethodDoesNotGiveTheVaultANewKey() throws Exception {
        browser.enrol(CODE, browser.addMethod(CODE), TestKeys.CODE_KEY);
        user.change("DELETE FROM vault.unlock_method");
        user.change("DELETE FROM session.vault_session");
        List<String> listCheck = user.texts(LIST_CHECK);
        String next = browser.addMethod(CODE);

        assertDamaged(() -> browser.enrol(CODE, next, TestKeys.CODE_KEY));

        assertEquals(List.of("VAULT_CODE UNTESTED"), user.texts(METHODS));
        assertEquals(listCheck, user.texts(LIST_CHECK));
        assertEquals(0, user.sessions());
    }

    @Test
    void anOldLoginLeavesAllAsItWas() throws Exception {
        UnlockCall old = UnlockCall.logIn(user.sub, Instant.EPOCH);
        String code = old.addMethod(CODE);

        user.assertNoSession(401, "login_required", old.enrol(CODE, code, TestKeys.CODE_KEY));

        assertEquals(List.of("VAULT_CODE UNTESTED"), user.texts(METHODS));
        assertEquals(List.of(), user.texts(LIST_CHECK));
        assertEquals(List.of("STARTED"), user.checks());
    }

    /** Each browser would make its own vault key, so only one may win. */
    @RepeatedTest(5)
    void ofTwoFirstMethodsAtTheSameTimeOneMakesTheKey() throws Exception {
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());
        String code = startEnrolment(CODE, browser.addMethod(CODE));
        String paper = browser.addMethod(PAPER);
        String ofTheOther =
                made(other.start(CheckPurpose.ENROL_METHOD, PAPER, paper)).getString("id");

        List<Integer> answers =
                atTheSameTime(
                        () -> browser.send(code, TestKeys.CODE_KEY).statusCode(),
                        () -> other.send(ofTheOther, TestKeys.RECOVERY_KEY).statusCode());

        assertEquals(List.of(200, 423), answers);
        assertEquals(1, user.sessions());
        assertEquals(
                1, user.texts(METHODS).stream().filter(row -> row.contains("ENROLLED")).count());
    }

    @Test
    void theKeyIsInNoLogNoTableAndNoAnswer() throws Exception {
        String key = TestKeys.CODE_KEY;
        String code = browser.addMethod(CODE);
        List<HttpResponse<String>> answers = new ArrayList<>();

        String log =
                LogLines.ofRequests(() ->
                                answers.add(UnlockUsers.done(() -> browser.enrol(CODE, code, key))))
                        .toString();

        assertEquals(200, answers.getFirst().statusCode());
        assertTrue(log.contains("/api/vault/checks/{checkId}/unlock-key"), log);
        String rows = AllRows.text().replace("\n", "").replace("\r", "");
        assertTrue(rows.contains(code), "the search finds a row");
        byte[] bytes = key.getBytes(StandardCharsets.US_ASCII);
        for (String text :
                List.of(
                        key,
                        HexFormat.of().formatHex(bytes),
                        Base64.getEncoder().withoutPadding().encodeToString(bytes),
                        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes))) {
            assertFalse(rows.contains(text), "the database");
            assertFalse(log.contains(text), "the log");
            assertFalse(answers.getFirst().body().contains(text), "the answer");
        }
    }

    private String startEnrolment(MethodKind kind, String method) throws Exception {
        return made(browser.start(CheckPurpose.ENROL_METHOD, kind, method)).getString("id");
    }

    private void assertDamaged(Callable<HttpResponse<String>> request) {
        List<HttpResponse<String>> answers = new ArrayList<>();
        String log = LogLines.ofRequests(() -> answers.add(UnlockUsers.done(request))).toString();

        assertRefused(409, "method_list_damaged", answers.getFirst());
        assertEquals(List.of(), UnlockCall.vaultCookies(answers.getFirst()));
        assertTrue(log.contains("security_alarm"), log);
        assertEquals("SECURITY_ALARM", user.accessLog().getLast());
        assertEquals(List.of("FAILED", "USED"), user.checks());
    }

    private static List<Integer> atTheSameTime(Callable<Integer> one, Callable<Integer> two)
            throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        List<Integer> answers = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> running = new ArrayList<>();
            for (Callable<Integer> request : List.of(one, two)) {
                running.add(
                        threads.submit(() -> {
                            start.await(30, TimeUnit.SECONDS);
                            return request.call();
                        }));
            }
            for (Future<Integer> answer : running) {
                answers.add(answer.get());
            }
        }
        return answers.stream().sorted().toList();
    }

    private boolean keysOpenTheSameVault(String... unlockKeys) {
        return users.connection.asUser(user.sub, tx -> TestKeys.openTheSameVault(tx, unlockKeys));
    }
}
