package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Steps 5 to 8 of the checks, with a real login and the real database (docs/spec/03, section 2).
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-01", "NFR-14", "NFR-16"})
class NeededStateTest {

    private static final String START = "/api/test-needs/";
    private static final String BODY = "{\"name\": \"TEST-name\"}";
    private static final String[] FROM_OUR_PAGE = {
        "X-Docvault-Request", "1", "Origin", "https://localhost:8443"
    };

    private static final String[] JSON_FROM_OUR_PAGE = {
        "X-Docvault-Request",
        "1",
        "Origin",
        "https://localhost:8443",
        "Content-Type",
        "application/json"
    };

    private static TestUsers users;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new TestUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"login", "vault", "open", "editor"})
    void withoutALoginNoPathAnswers(String path) throws Exception {
        HttpResponse<String> response = TestBrowser.open().get(START + path);

        assertEquals(401, response.statusCode());
        assertEquals("", response.body());
    }

    @ParameterizedTest
    @CsvSource({
        ", login, 200, ",
        ", vault, 404, not_found",
        ", open, 423, vault_locked",
        "SETUP, vault, 200, ",
        "SETUP, open, 423, vault_locked",
        "ACTIVE, login, 200, ",
        "ACTIVE, vault, 200, ",
        "ACTIVE, open, 423, vault_locked",
        "CLOSING, login, 409, account_closing",
        "CLOSING, vault, 409, account_closing",
        "CLOSING, open, 409, account_closing"
    })
    void theVaultDecides(String vault, String path, int status, String code) throws Exception {
        String sub = users.add();
        TestBrowser browser = logIn(sub, "");
        browser.me();
        if (vault != null) {
            users.addVault(sub, vault);
        }

        assertAnswer(status, code, browser.get(START + path));
    }

    /** The role comes first, so nobody without it learns something about an account. */
    @ParameterizedTest
    @CsvSource({
        "'', ACTIVE, 403, role_missing",
        "'', CLOSING, 403, role_missing",
        "'\"operator\"', ACTIVE, 403, role_missing",
        "'\"sandbox-runner\"', ACTIVE, 403, role_missing",
        "'\"corpus-editor\"', ACTIVE, 200, ",
        "'\"corpus-editor\"', CLOSING, 409, account_closing"
    })
    void onlyAnEditorComesToAPathOfEditors(String roles, UserState state, int status, String code)
            throws Exception {
        String sub = users.add();
        TestBrowser browser = logIn(sub, roles);
        browser.me();
        users.change(sub, "en", state);

        assertAnswer(status, code, browser.get(START + "editor"));
    }

    @Test
    void onlyAnOperatorComesToAPathOfOperators() throws Exception {
        assertRefused(
                403, "role_missing", post(logIn(users.add(), "\"corpus-editor\""), "operator"));
        assertAnswer(200, null, post(logIn(users.add(), "\"operator\""), "operator"));
    }

    /** The state is checked before the content type, and a refused body does no harm. */
    @Test
    void theBodyIsNotLookedAt() throws Exception {
        TestBrowser browser = logIn(users.add(), "");
        for (int call = 0; call < 3; call++) {
            assertRefused(423, "vault_locked", post(browser, "open"));
            assertRefused(
                    423,
                    "vault_locked",
                    browser.send("POST", START + "open", "CANARY-".repeat(9_000), FROM_OUR_PAGE));
        }
    }

    @Test
    void anotherMethodOrPathIsRefused() throws Exception {
        TestBrowser browser = logIn(users.add(), "");

        assertRefused(405, "method_not_allowed", post(browser, "login"));
        assertRefused(404, "not_found", browser.get(START + "nothing"));
        assertAnswer(200, null, browser.get(START + "parts/other"));
        assertRefused(423, "vault_locked", browser.get(START + "parts/open"));
        assertEquals(423, browser.send("HEAD", START + "open", "").statusCode());
        assertEquals(200, browser.send("HEAD", START + "login", "").statusCode());
    }

    /**
     * Quarkus would lead these paths to the resource, but the checks before it see another path.
     */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "/api/test/../test-needs/open",
                "/api/test/%2e%2e/test-needs/open",
                "/api/test-needs//open",
                "/api/test-needs/ope%6E",
                "/api/test-needs/parts/open;a=b",
                "/api/test-needs/parts/ope%6E",
                "/api/test-needs/parts;a=b/open"
            })
    void aPathInAnotherFormIsNotFound(String path) throws Exception {
        assertRefused(404, "not_found", logIn(users.add(), "").get(path));
    }

    /** Only GET /api/me makes the row (docs/spec/03, section 2). */
    @Test
    void theCheckMakesNoUserRow() throws Exception {
        String sub = users.add();

        assertAnswer(200, null, logIn(sub, "").get(START + "login"));

        assertEquals(List.of(), users.rowsOf(sub));
    }

    /** The isolation case: a vault of A opens nothing for B. */
    @Test
    void theVaultOfAnotherUserDoesNotCount() throws Exception {
        String a = users.add();
        TestBrowser browserOfA = logIn(a, "");
        browserOfA.me();
        users.addVault(a, "ACTIVE");

        assertAnswer(200, null, browserOfA.get(START + "vault"));
        assertRefused(404, "not_found", logIn(users.add(), "").get(START + "vault"));
    }

    private static TestBrowser logIn(String sub, String roles) throws Exception {
        return TestBrowser.open().logIn(TestBrowser.person(sub, "TEST-sid"), roles);
    }

    private static HttpResponse<String> post(TestBrowser browser, String path) throws Exception {
        return browser.send("POST", START + path, BODY, JSON_FROM_OUR_PAGE);
    }

    private static void assertAnswer(int status, String code, HttpResponse<String> response) {
        if (code == null) {
            assertEquals(NeedsProbe.DATA, TestBrowser.okay(response));
        } else {
            assertRefused(status, code, response);
        }
    }

    private static void assertRefused(int status, String code, HttpResponse<String> response) {
        assertEquals(status, response.statusCode(), response::body);
        assertEquals(code, new JsonObject(response.body()).getString("code"));
        assertFalse(response.body().contains("CANARY-"), response::body);
    }
}
