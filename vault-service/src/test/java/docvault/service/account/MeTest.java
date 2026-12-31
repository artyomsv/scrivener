package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.net.http.HttpResponse;
import java.util.List;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** GET /api/me with real cookies and the real database. Only Keycloak is a stand-in. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-01", "NFR-11", "NFR-17"})
class MeTest {

    private static final String ME = "/api/me";
    private static final String PROBE = "/api/test/login";
    private static final String CLOSED = "/api/test-closed";
    private static final String SID = "TEST-sid";

    private static final JsonObject NOBODY =
            new JsonObject(
                    """
                    {"appState": "ANONYMOUS", "roles": [], "version": "local"}
                    """);

    private static TestUsers users;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new TestUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    /** TestKeycloak sets a shorter one. */
    @Test
    void quarkusWaitsTenSecondsForKeycloak() {
        assertEquals(
                "10S",
                ConfigProvider.getConfig()
                        .getValue("quarkus.tls.login.handshake-timeout", String.class));
    }

    /** The whole answer, so a new field is seen here. */
    @Test
    void withoutALoginItSaysOnlyThat() throws Exception {
        assertEquals(NOBODY, TestBrowser.open().me());
    }

    @Test
    void theFirstCallMakesOneRowAndTheNextOnesKeepIt() throws Exception {
        String sub = users.add();
        TestBrowser browser = logIn(sub);
        assertEquals(List.of(), users.rowsOf(sub));

        JsonObject expected =
                new JsonObject(
                        """
                        {"appState": "NO_VAULT", "roles": [], "language": "en", "version": "local",
                         "loginEndsAt": "1970-01-01T10:00:00Z"}
                        """);
        JsonObject first = browser.me();
        String logUserId = users.logUserIdOf(sub);
        assertEquals(first, browser.me());
        JsonObject otherLogin =
                TestBrowser.open().logIn(TestBrowser.person(sub, "TEST-sid-2"), "").me();
        assertNotEquals(takeMark(first), takeMark(otherLogin));
        assertEquals(expected, first);
        assertEquals(expected, otherLogin);

        assertEquals(List.of("en ACTIVE"), users.rowsOf(sub));
        assertEquals(logUserId, users.logUserIdOf(sub));
    }

    @ParameterizedTest
    @CsvSource({
        "ACTIVE, SETUP, SETUP",
        "ACTIVE, ACTIVE, LOCKED",
        "ACTIVE, CLOSING, CLOSING",
        "CLOSING, ACTIVE, CLOSING",
        "CLOSING, , CLOSING"
    })
    void theStateComesFromTheTwoStoredStates(UserState user, String vault, String expected)
            throws Exception {
        String sub = users.add();
        TestBrowser browser = logIn(sub);
        browser.me();
        users.change(sub, "de", user);
        if (vault != null) {
            users.addVault(sub, vault);
        }

        JsonObject me = browser.me();

        assertEquals(expected, me.getString("appState"));
        assertEquals("de", me.getString("language"));
    }

    @Test
    void nameEmailAndTheRolesOfPeopleAreShown() throws Exception {
        String claims =
                TestBrowser.person(users.add(), SID)
                        + ", \"name\": \"TEST-name\", \"email\": \"TEST@example.invalid\"";
        TestBrowser browser =
                TestBrowser.open()
                        .logIn(claims, "\"operator\", \"sandbox-runner\", \"corpus-editor\"");

        JsonObject me = browser.me();

        assertEquals("TEST-name", me.getString("name"));
        assertEquals("TEST@example.invalid", me.getString("email"));
        assertEquals(new JsonArray(List.of("corpus-editor", "operator")), me.getValue("roles"));
    }

    /**
     * Quarkus takes these tokens. The user name and the other token name a person, but no "sub".
     */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "'sub': 'TEST-half'",
                "'sub': 'TEST-half', 'sid': ''",
                "'sub': 'TEST-half', 'sid': 0",
                "'sid': 'TEST-sid'",
                "'sid': 'TEST-sid', 'sub': ' '",
                "'sid': 'TEST-sid', 'preferred_username': 'TEST-half', 'upn': 'TEST-half'"
            })
    void aTokenWithoutSubOrSidIsNoLogin(String claims) throws Exception {
        TestBrowser browser = TestBrowser.open().logIn(claims.replace('\'', '"'), "\"operator\"");

        assertEquals(NOBODY, browser.me());
        assertEquals(401, browser.get(CLOSED).statusCode());
        assertEquals(401, browser.get(PROBE + "/sub").statusCode());
        HttpResponse<String> login = browser.get("/api/auth/login");
        assertEquals(302, login.statusCode());
        assertTrue(login.headers().firstValue("Location").orElseThrow().contains("/auth?"));
        assertEquals(List.of(), users.rowsOf("TEST-half"));
        assertEquals(List.of(), users.rowsOf("TEST-other"));
    }

    /** The counterpart: with a whole login the closed path is open, but no resource has it. */
    @Test
    void aWholeLoginOpensTheClosedPaths() throws Exception {
        String sub = users.add();
        TestBrowser browser = logIn(sub);

        assertEquals(404, browser.get(CLOSED).statusCode());
        assertEquals(new JsonArray(List.of(sub)), array(browser.get(PROBE + "/sub")));
    }

    @Test
    void aBrokenLoginCookieIsNoLogin() throws Exception {
        HttpResponse<String> response =
                TestBrowser.open().get(ME, "Cookie", "q_session=CANARY-value");

        assertEquals(NOBODY, new JsonObject(TestBrowser.okay(response)));
    }

    @Test
    void subSidAndTheLoginTimeComeOnlyFromTheIdToken() throws Exception {
        String sub = users.add();
        String claims = TestBrowser.person(sub, SID);
        String[] foreign = {
            "sub", "TEST-other",
            "sid", "TEST-other",
            "auth_time", "9999999999",
            "X-Forwarded-User", "TEST-other",
            "X-Remote-User", "TEST-other",
            "docvault.sub", "TEST-other"
        };

        assertAll(
                () ->
                        assertEquals(
                                new JsonArray(List.of(sub, SID, "1970-01-01T00:16:40Z")),
                                array(
                                        TestBrowser.open()
                                                .logIn(claims + ", \"auth_time\": 1000", "")
                                                .get(PROBE, foreign))),
                () ->
                        assertEquals(
                                new JsonArray(List.of(sub, SID, "1970-01-01T00:00:00Z")),
                                array(TestBrowser.open().logIn(claims, "").get(PROBE, foreign))),
                () -> assertEquals(new JsonArray(), array(TestBrowser.open().get(PROBE, foreign))));
    }

    /**
     * The end of the login is its time plus docvault.session.login-max. A fresh login keeps the sid
     * and has a new time (docs/spec/01, section 12.2), so it is the same login with a later end.
     */
    @Test
    void theEndOfTheLoginComesFromItsTime() throws Exception {
        String claims = TestBrowser.person(users.add(), SID) + ", \"auth_time\": ";

        JsonObject before = TestBrowser.open().logIn(claims + 1000, "").me();
        JsonObject fresh = TestBrowser.open().logIn(claims + 4600, "").me();

        assertEquals("1970-01-01T10:16:40Z", before.getString("loginEndsAt"));
        assertEquals("1970-01-01T11:16:40Z", fresh.getString("loginEndsAt"));
        assertEquals(takeMark(before), takeMark(fresh));
    }

    /** The isolation case of this path. A has all that B does not have. */
    @Test
    void userBGetsNothingOfUserA() throws Exception {
        String a = users.add();
        String b = users.add();
        String claims =
                TestBrowser.person(a, "TEST-sid-a")
                        + ", \"name\": \"TEST-name-a\", \"email\": \"TEST-a@example.invalid\""
                        + ", \"auth_time\": 1000";
        TestBrowser browserOfA = TestBrowser.open().logIn(claims, "\"operator\"");
        browserOfA.me();
        users.change(a, "de", UserState.ACTIVE);
        users.addVault(a, "ACTIVE");
        JsonObject before = browserOfA.me();
        assertEquals("LOCKED", before.getString("appState"));
        assertEquals("1970-01-01T10:16:40Z", before.getString("loginEndsAt"));

        String claimsOfB = TestBrowser.person(b, "TEST-sid-b") + ", \"auth_time\": 2000";
        TestBrowser browserOfB = TestBrowser.open().logIn(claimsOfB, "");
        JsonObject answer =
                new JsonObject(
                        TestBrowser.okay(
                                browserOfB.get(ME, "sub", a, "X-Forwarded-User", a, "X-User", a)));
        // The mark is of B's own login.
        assertNotEquals(before.getString("loginMark"), takeMark(answer));

        assertEquals(
                new JsonObject(
                        """
                        {"appState": "NO_VAULT", "roles": [], "language": "en", "version": "local",
                         "loginEndsAt": "1970-01-01T10:33:20Z"}
                        """),
                answer);
        assertEquals(400, browserOfB.get(ME + "?sub=" + a).statusCode());
        assertEquals(before, browserOfA.me());
        assertEquals(List.of("de ACTIVE"), users.rowsOf(a));
        assertEquals(List.of("en ACTIVE"), users.rowsOf(b));
        assertNotEquals(users.logUserIdOf(a), users.logUserIdOf(b));
    }

    /** The rest of the answer is then the same for each login. */
    private static String takeMark(JsonObject me) {
        String mark = (String) me.remove("loginMark");
        assertTrue(mark.matches("[A-Za-z0-9_-]{22}"), "16 bytes");
        return mark;
    }

    private static TestBrowser logIn(String sub) throws Exception {
        return TestBrowser.open().logIn(TestBrowser.person(sub, SID), "");
    }

    private static JsonArray array(HttpResponse<String> response) {
        return new JsonArray(TestBrowser.okay(response));
    }
}
