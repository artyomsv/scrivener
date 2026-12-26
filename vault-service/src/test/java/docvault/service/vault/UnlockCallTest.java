package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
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
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** T-VCO-06 and the unlock itself, with a real login, real keys and the real database. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-02", "FR-14", "FR-17", "NFR-02"})
class UnlockCallTest {

    private static final int MOST_OPEN = 8;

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
        user = users.add();
        browser = user.browser;
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @ParameterizedTest
    @EnumSource(MethodKind.class)
    void eachOfTheTwoKeysOpensTheVault(MethodKind kind) throws Exception {
        String id = browser.start(kind);

        HttpResponse<String> answer = browser.send(id, keyOf(kind));

        assertEquals(200, answer.statusCode(), answer::body);
        JsonObject check = new JsonObject(answer.body());
        assertEquals(id, check.getString("id"));
        assertEquals("USED", check.getString("state"));
        assertEquals(1, UnlockCall.vaultCookies(answer).size());
        assertTrue(vaults.openNow().contains(user.vault().id()));
        assertEquals(1, user.sessions());
        assertEquals(List.of("USED"), user.checks());
        assertEquals(
                List.of(kind + " true"),
                user.texts(
                        "SELECT kind || ' ' || (last_used_at IS NOT NULL)::text"
                                + " FROM vault.unlock_method WHERE last_used_at IS NOT NULL"));
        assertEquals(
                kind == MethodKind.RECOVERY_KEY
                        ? List.of("RECOVERY_KEY_USED", "VAULT_UNLOCKED")
                        : List.of("VAULT_UNLOCKED"),
                user.accessLog());
    }

    /** Each key belongs to one method, so also the right key of the other kind is a wrong one. */
    @ParameterizedTest
    @EnumSource(MethodKind.class)
    void theKeyOfTheOtherKindOpensNothing(MethodKind kind) throws Exception {
        String other = kind == MethodKind.VAULT_CODE ? TestKeys.RECOVERY_KEY : TestKeys.CODE_KEY;

        user.assertNoSession(422, "unlock_failed", browser.unlock(kind, other));

        assertEquals(List.of("FAILED"), user.checks());
        assertEquals(List.of("VAULT_UNLOCK_FAILED"), user.accessLog());
    }

    @Test
    void anotherBodyIsNoKeyAndTheCheckStillWaits() throws Exception {
        String id = browser.start(MethodKind.VAULT_CODE);
        String key = TestKeys.CODE_KEY;

        for (String body : List.of("", key.substring(1), key + "0", key.repeat(2))) {
            user.assertNoSession(400, "malformed_request", browser.send(id, body));
        }
        String json = "application/json";
        user.assertNoSession(415, "media_type_refused", browser.send(id, key, json));

        assertEquals(List.of("STARTED"), user.checks());
        assertEquals(200, browser.send(id, key).statusCode());
    }

    @Test
    void aCheckThatIsUsedOldOrForeignTakesNoKey() throws Exception {
        String key = TestKeys.CODE_KEY;
        String used = browser.start(MethodKind.VAULT_CODE);
        assertEquals(200, browser.send(used, key).statusCode());
        assertRefused(409, "state_conflict", browser.send(used, key));
        assertEquals(1, user.sessions());

        String id = browser.start(MethodKind.VAULT_CODE);
        UnlockCall otherLogin = UnlockCall.logIn(user.sub, Instant.now());
        assertRefused(404, "not_found", otherLogin.send(id, key));
        assertRefused(404, "not_found", users.add().browser.send(id, key));
        assertRefused(404, "not_found", browser.send("TEST-no-id", key));
        user.change("UPDATE session.unlock_check SET expires_at = now() WHERE state = 'STARTED'");
        assertRefused(410, "check_expired", browser.send(id, key));
        assertEquals(1, user.sessions());
    }

    /** L08: ten wrong keys, and then also the right one must wait. */
    @Test
    void afterTenWrongKeysTheRightOneMustWait() throws Exception {
        String waiting = UnlockCall.logIn(user.sub, Instant.now()).start(MethodKind.VAULT_CODE);
        for (int number = 0; number < FailureLimit.MAX_FAILED; number++) {
            assertRefused(
                    422,
                    "unlock_failed",
                    browser.unlock(MethodKind.VAULT_CODE, TestKeys.RECOVERY_KEY));
        }

        user.assertNoSession(429, "too_many_requests", browser.send(waiting, TestKeys.CODE_KEY));
        User other = users.add();
        assertEquals(200, other.unlock().statusCode());
    }

    @Test
    void withoutAPlaceTheCheckIsUsedAndThereIsNoSession() throws Exception {
        for (int number = 0; number < MOST_OPEN; number++) {
            User one = users.add();
            assertEquals(200, one.unlock().statusCode());
        }

        user.assertNoSession(503, "vault_capacity_reached", user.unlock());

        assertEquals(List.of("USED"), user.checks());
        assertEquals(List.of(), user.accessLog());
    }

    /** The key was right, so the check still waits for the new login. */
    @Test
    void anOldLoginOpensNothing() throws Exception {
        UnlockCall old = UnlockCall.logIn(user.sub, Instant.EPOCH);

        user.assertNoSession(
                401, "login_required", old.unlock(MethodKind.VAULT_CODE, TestKeys.CODE_KEY));

        assertEquals(List.of("STARTED"), user.checks());
    }

    @RepeatedTest(5)
    void ofTwoEqualKeysAtTheSameTimeOneOpensTheVault() throws Exception {
        String id = browser.start(MethodKind.VAULT_CODE);
        CyclicBarrier start = new CyclicBarrier(2);
        Callable<Integer> send =
                () -> {
                    start.await(30, TimeUnit.SECONDS);
                    return browser.send(id, TestKeys.CODE_KEY).statusCode();
                };
        List<Integer> answers = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            for (Future<Integer> answer : threads.invokeAll(List.of(send, send))) {
                answers.add(answer.get());
            }
        }

        assertEquals(List.of(200, 409), answers.stream().sorted().toList());
        assertEquals(1, user.sessions());
    }

    @Test
    void theKeyIsInNoLogNoTableAndNoAnswer() throws Exception {
        List<HttpResponse<String>> answers = new ArrayList<>();
        String key = TestKeys.CODE_KEY;

        String log =
                LogLines.ofRequests(
                                () -> {
                                    answers.add(
                                            UnlockUsers.done(() ->
                                                    browser.unlock(MethodKind.RECOVERY_KEY, key)));
                                    answers.add(
                                            UnlockUsers.done(() ->
                                                    browser.unlock(
                                                            MethodKind.VAULT_CODE, key + 1)));
                                    answers.add(
                                            UnlockUsers.done(() ->
                                                    browser.unlock(MethodKind.VAULT_CODE, key)));
                                })
                        .toString();

        assertEquals(
                List.of(422, 400, 200), answers.stream().map(HttpResponse::statusCode).toList());
        assertTrue(log.contains("/api/vault/checks/{checkId}/unlock-key"), log);
        String rows = AllRows.text().replace("\n", "").replace("\r", "");
        assertTrue(
                formsOf(publicKeyOfTheCode()).stream().anyMatch(rows::contains),
                "the search finds a row");
        List<String> forbidden = new ArrayList<>(formsOf(key.getBytes(StandardCharsets.US_ASCII)));
        forbidden.addAll(formsOf(TestKeys.VAULT_KEY.copy()));
        forbidden.add(key);
        for (String text : forbidden) {
            assertFalse(rows.contains(text), "the database");
            assertFalse(log.contains(text), "the log");
            assertFalse(answers.stream().anyMatch(a -> a.body().contains(text)), "the answers");
        }
    }

    private byte[] publicKeyOfTheCode() {
        return users.connection.asUser(
                user.sub,
                tx -> {
                    VaultRef vault = new VaultDao().mine(tx).orElseThrow();
                    return TestKeys.publicKeyOf(
                            vault, TestKeys.codeOf(tx, vault), MethodKind.VAULT_CODE);
                });
    }

    private static String keyOf(MethodKind kind) {
        return kind == MethodKind.VAULT_CODE ? TestKeys.CODE_KEY : TestKeys.RECOVERY_KEY;
    }

    private static List<String> formsOf(byte[] bytes) {
        return List.of(
                HexFormat.of().formatHex(bytes),
                Base64.getEncoder().withoutPadding().encodeToString(bytes),
                Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
    }
}
