package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.PoolSettings;
import docvault.service.db.RowLocks;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.web.ChangesCall;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** GET and PATCH /api/account (docs/spec/03, section 9). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-13", "FR-92"})
class AccountSettingsTest {

    private static final String PATH = "/api/account";
    private static final String[] FROM_OUR_PAGE = {
        "X-Docvault-Request",
        "1",
        "Origin",
        "https://localhost:8443",
        "Content-Type",
        "application/json"
    };

    /** L55, the maximum and the default. */
    private static final long MOST = 20_000_000;

    private static TestUsers users;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new TestUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    /** The whole answer, so a new field is seen here. */
    @Test
    void aNewAccountHasTheDefaults() throws Exception {
        assertEquals(account("en", MOST), read(newUser(users.add())));
    }

    @Test
    void eachSettingIsKeptAndTheOtherOneStays() throws Exception {
        TestBrowser browser = newUser(users.add());

        assertEquals(account("de", MOST), changed(browser, "{\"language\": \"de\"}"));
        assertEquals(account("de", 10_000), changed(browser, "{\"monthLimitMicros\": 10000}"));
        assertEquals(account("en", 10_000), changed(browser, "{\"language\": \"en\"}"));
        assertEquals(account("en", 10_000), changed(browser, "{}"));
        assertEquals(account("en", 10_000), read(browser));
        assertEquals(
                account("de", 0),
                changed(browser, "{\"language\": \"de\", \"monthLimitMicros\": 0}"));
        assertEquals("de", browser.me().getString("language"));
    }

    /** The request comes while another one writes the same row. */
    @Test
    void twoChangesAtTheSameTimeKeepBoth() throws Exception {
        String sub = users.add();
        TestBrowser browser = newUser(sub);
        try (OneConnection other = new OneConnection();
                ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<JsonObject> answer =
                    other.asUser(
                            sub,
                            tx -> {
                                tx.update("UPDATE vault.app_user SET language = 'de'", Binder.NONE);
                                Future<JsonObject> sent =
                                        thread.submit(() ->
                                                changed(browser, "{\"monthLimitMicros\": 10000}"));
                                RowLocks.untilOneWaits();
                                return sent;
                            });

            assertEquals(account("de", 10_000), answer.get());
        }
        assertEquals(account("de", 10_000), read(browser));
    }

    @Test
    void nullSetsTheDefaultAgain() throws Exception {
        String sub = users.add();
        TestBrowser browser = newUser(sub);
        changed(browser, "{\"monthLimitMicros\": 10000}");
        assertEquals(List.of("10000"), limitOf(sub));

        assertEquals(account("en", MOST), changed(browser, "{\"monthLimitMicros\": null}"));

        // The maximum of today is not stored, so a new maximum is also the new default.
        assertEquals(List.of("default"), limitOf(sub));
    }

    @Test
    void theMaximumItselfIsPermitted() throws Exception {
        TestBrowser browser = newUser(users.add());

        assertEquals(account("en", MOST), changed(browser, "{\"monthLimitMicros\": " + MOST + "}"));
    }

    /** The good language of the same request is not stored either. */
    @ParameterizedTest
    @CsvSource({
        "20000001, too_large",
        "9223372036854775807, too_large",
        "9223372036854775808, too_large",
        "-1, too_small",
        "-9223372036854775809, too_small"
    })
    void aLimitOutsideTheRangeIsRefused(String limit, String fault) throws Exception {
        TestBrowser browser = newUser(users.add());

        HttpResponse<String> answer =
                change(browser, "{\"language\": \"de\", \"monthLimitMicros\": " + limit + "}");

        assertRefused(400, "invalid_field", answer);
        assertEquals(
                new JsonObject().put("name", "monthLimitMicros").put("code", fault),
                new JsonObject(answer.body()).getJsonArray("fields").getJsonObject(0));
        assertEquals(account("en", MOST), read(browser));
    }

    /** The operator made the maximum smaller after the person set the limit. */
    @Test
    void aStoredLimitOverTheMaximumDoesNotCount() throws Exception {
        String sub = users.add();
        TestBrowser browser = newUser(sub);
        users.setMonthLimit(sub, MOST + 1);

        assertEquals(account("en", MOST), read(browser));
    }

    /** B has the same rights, and the row of A stays the same. */
    @Test
    void userBChangesAndSeesOnlyTheOwnRow() throws Exception {
        TestBrowser browserOfA = newUser(users.add());
        TestBrowser browserOfB = newUser(users.add());
        changed(browserOfA, "{\"language\": \"de\", \"monthLimitMicros\": 10000}");

        assertEquals(account("en", MOST), read(browserOfB));
        assertEquals(account("en", 0), changed(browserOfB, "{\"monthLimitMicros\": 0}"));

        assertEquals(account("de", 10_000), read(browserOfA));
    }

    /** Nobody has unlocked a vault here. In a deletion, the person still sees the account. */
    @ParameterizedTest
    @CsvSource({
        ", ACTIVE, NO_VAULT",
        "SETUP, ACTIVE, SETUP",
        "ACTIVE, ACTIVE, LOCKED",
        "ACTIVE, CLOSING, CLOSING"
    })
    void thePathsWorkWithoutAnOpenVault(String vault, UserState user, String appState)
            throws Exception {
        String sub = users.add();
        TestBrowser browser = newUser(sub);
        if (vault != null) {
            users.addVault(sub, vault);
        }
        users.change(sub, "en", user);
        assertEquals(appState, browser.me().getString("appState"));

        JsonObject expected = account("de", MOST).put("state", user.name());
        assertEquals(expected, changed(browser, "{\"language\": \"de\"}"));
        assertEquals(expected, read(browser));
    }

    /** The row comes only from GET /api/me, as before the first vault. */
    @Test
    void withoutAUserRowThePageStartsAgain() throws Exception {
        String sub = users.add();
        TestBrowser browser = logIn(sub);

        assertRefused(401, "login_required", browser.get(PATH));
        assertRefused(401, "login_required", change(browser, "{\"language\": \"de\"}"));

        assertEquals(List.of(), users.rowsOf(sub));
    }

    /** Each other browser of the person hears it, and nobody else. Reading is no change. */
    @Test
    void theOtherBrowsersHearOfAChange() throws Exception {
        String sub = users.add();
        TestBrowser desktop = newUser(sub);
        users.addVault(sub, "ACTIVE");
        ChangesCall phone = ChangesCall.startedBy(newUser(sub));
        String other = users.add();
        TestBrowser browserOfOther = newUser(other);
        users.addVault(other, "ACTIVE");
        ChangesCall phoneOfOther = ChangesCall.startedBy(browserOfOther);
        List<String> item = List.of("account " + vaultOf(sub));

        changed(desktop, "{\"language\": \"de\"}");
        assertEquals(item, phone.nextItems());
        changed(desktop, "{\"monthLimitMicros\": null}");
        assertEquals(item, phone.nextItems());
        read(desktop);
        changed(desktop, "{}");
        assertRefused(400, "invalid_field", change(desktop, "{\"monthLimitMicros\": -1}"));

        assertEquals(List.of(), phone.nextItems());
        assertEquals(List.of(), phoneOfOther.nextItems());
    }

    /** The change feed names an account by its vault, so there is nothing to send. */
    @Test
    void withoutAVaultAChangeHasNoItem() throws Exception {
        String sub = users.add();
        TestBrowser desktop = newUser(sub);
        ChangesCall phone = ChangesCall.startedBy(newUser(sub));

        changed(desktop, "{\"language\": \"de\", \"monthLimitMicros\": 0}");

        assertEquals(List.of(), phone.nextItems());
    }

    /** A text of the client is in no answer and in no log. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"language\": \"CANARY-language\"}",
                "{\"monthLimitMicros\": \"CANARY-limit\"}",
                "{\"monthLimitMicros\": {\"CANARY-name\": \"CANARY-value\"}}",
                "{\"monthLimitMicros\": 0.5, \"language\": \"de\"}",
                "{\"CANARY-field\": 0}",
                "{\"language\": \"de\", \"language\": \"CANARY-second\"}",
                "CANARY-body"
            })
    void aWrongBodyIsInNoAnswerAndInNoLog(String body) throws Exception {
        TestBrowser browser = newUser(users.add());

        List<JsonObject> lines =
                LogLines.ofRequests(() -> assertEquals(400, quietly(browser, body).statusCode()));

        assertFalse(lines.isEmpty());
        assertFalse(lines.toString().contains("CANARY-"), lines::toString);
        assertFalse(quietly(browser, body).body().contains("CANARY-"));
        assertEquals(account("en", MOST), read(browser));
    }

    /** The log has the path and the status, and neither a name of a field nor a value. */
    @Test
    void theLogHasNoSetting() throws Exception {
        TestBrowser browser = newUser(users.add());
        String body = "{\"language\": \"de\", \"monthLimitMicros\": 10007}";

        List<JsonObject> lines =
                LogLines.ofRequests(() -> assertEquals(200, quietly(browser, body).statusCode()));

        assertTrue(lines.toString().contains(PATH), lines::toString);
        for (JsonObject line : lines) {
            assertFalse(line.encode().contains("onthLimit"), line::encode);
            assertFalse(line.encode().contains("anguage"), line::encode);
            assertTrue(
                    line.stream()
                            .noneMatch(field -> "10007".equals(String.valueOf(field.getValue()))),
                    line::encode);
        }
    }

    private static HttpResponse<String> quietly(TestBrowser browser, String body) {
        try {
            return change(browser, body);
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JsonObject account(String language, long limit) {
        return new JsonObject()
                .put("language", language)
                .put("monthLimitMicros", limit)
                .put("maxMonthLimitMicros", MOST)
                .put("state", "ACTIVE");
    }

    private static TestBrowser logIn(String sub) throws IOException, InterruptedException {
        return TestBrowser.open().logIn(TestBrowser.person(sub, "TEST-sid"), "");
    }

    private static TestBrowser newUser(String sub) throws IOException, InterruptedException {
        TestBrowser browser = logIn(sub);
        browser.me();
        return browser;
    }

    private static JsonObject read(TestBrowser browser) throws IOException, InterruptedException {
        return new JsonObject(TestBrowser.okay(browser.get(PATH)));
    }

    private static JsonObject changed(TestBrowser browser, String body)
            throws IOException, InterruptedException {
        return new JsonObject(TestBrowser.okay(change(browser, body)));
    }

    private static HttpResponse<String> change(TestBrowser browser, String body)
            throws IOException, InterruptedException {
        return browser.send("PATCH", PATH, body, FROM_OUR_PAGE);
    }

    private static void assertRefused(int status, String code, HttpResponse<String> answer) {
        assertEquals(status, answer.statusCode(), answer::body);
        assertEquals(code, new JsonObject(answer.body()).getString("code"));
    }

    private static List<String> limitOf(String sub) {
        return users.texts(
                sub, "SELECT coalesce(month_limit_micros::text, 'default') FROM vault.app_user");
    }

    private static String vaultOf(String sub) {
        return users.texts(sub, "SELECT id::text FROM vault.vault").getFirst();
    }
}
