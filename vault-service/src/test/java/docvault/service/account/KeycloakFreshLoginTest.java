package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * T-SES-11, the part of the fresh login, with the real Keycloak (docs/spec/01, section 12.2). No
 * message of an assertion holds a value of a login.
 */
@QuarkusTest
@WithTestResource(TestKeycloak.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-16", "NFR-16"})
class KeycloakFreshLoginTest {

    private static final String FRESH_LOGIN = "/api/auth/login?prompt=login";
    private static final String PERSON = "/api/test/login";
    private static final String ACTION = "/api/test/login/fresh";
    private static final String NEEDS_LOGIN = "/api/test-needs/login";
    private static final String NEEDS_MARK = "/api/test-needs/login-mark";

    private static final Set<String> SECRETS = ConcurrentHashMap.newKeySet();

    private final HeldOutput output = new HeldOutput();

    @Inject LoginService service;

    /** TestKeycloak sets it. It changes who answers at the address of Keycloak. */
    Consumer<String> wayToKeycloak;

    @BeforeEach
    void start() throws Exception {
        SECRETS.addAll(List.of(config(TestKeycloak.PASSWORD), config(TestKeycloak.KEY)));
        SECRETS.add(Files.readString(Path.of(config("docvault.login.secret-file"))));
        output.start();
    }

    @AfterEach
    void noSecretIsInTheOutput() {
        // Else a red test leaves the fault to the next one for some seconds.
        service.hasAnswered();
        output.endWithout(SECRETS);
    }

    @Test
    void afterAFreshLoginTheSameCallPasses() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-16");
        JsonArray before = person(browser);
        waitUntilTheLoginIsOld();
        assertOld(browser);

        logInAgain(browser);
        assertEquals(200, browser.get(ACTION).statusCode());

        JsonArray after = person(browser);
        assertTrue(before.getString(0).equals(after.getString(0)), "it is the same person");
        assertTrue(before.getString(1).equals(after.getString(1)), "the sid is the same");
        assertTrue(timeOf(after).isAfter(timeOf(before)), "the time of the login is new");
    }

    /** Keycloak counts the password also when the person has no second factor before it. */
    @Test
    void theFirstLoginOfAPersonIsFresh() throws Exception {
        KeycloakBrowser browser =
                KeycloakBrowser.afterThePassword(TestKeycloak.NEW_PERSON, SECRETS);
        String key = browser.newKey();
        String code = OneTimeCode.of(key, 0);
        SECRETS.add(code);

        assertTrue(
                browser.send(Map.of("totpSecret", key, "totp", code, "userLabel", "TEST")),
                "the browser is on the start page");

        assertEquals(200, browser.get(ACTION).statusCode());
    }

    /**
     * The usual case: a token lives as long as a login is fresh. So the same request first renews
     * the token, which writes the login cookie, and then deletes this cookie.
     */
    @Test
    void anEndedTokenBeforeThePathChangesNothing() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-18");
        waitUntilTheLoginIsOld();

        logInAgain(browser);

        assertEquals(200, browser.get(ACTION).statusCode());
    }

    /**
     * Keycloak keeps the time of the login for all tokens of its session, so the copy gets the new
     * time. Only the missing nonce says that nobody typed a password there.
     */
    @Test
    void anOldCopyOfTheLoginIsNeverFresh() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-19");
        waitUntilTheLoginIsOld();
        assertOld(browser);
        Instant before = timeOf(person(browser));
        KeycloakBrowser thief = browser.copy();
        Instant endOfItsToken = Instant.now().plus(TestKeycloak.TOKEN_LIFE).plusSeconds(1);

        logInAgain(browser);
        // The login itself took a part of this time, so the new one is still fresh after it.
        Duration left = Duration.between(Instant.now(), endOfItsToken);
        Thread.sleep(left.isNegative() ? Duration.ZERO : left);

        assertRefusedWithANewTime(thief);
        assertTrue(timeOf(person(thief)).isAfter(before), "the copy has the new time");
    }

    /** The time of this login is still new enough. The page then asks for one more login. */
    @Test
    void aRenewedLoginNeedsANewOne() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-20");
        assertEquals(200, browser.get(ACTION).statusCode());
        String mark = markOf(browser);

        Thread.sleep(TestKeycloak.TOKEN_LIFE.plusSeconds(1));
        assertRefusedWithANewTime(browser);
        assertTaken(browser, mark);

        logInAgain(browser);
        assertEquals(200, browser.get(ACTION).statusCode());
        assertTaken(browser, mark);
    }

    /** All tabs have one login, so this is also the login of another tab. */
    @Test
    void afterALogoutTheSamePersonHasAnotherLogin() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-34");
        String mark = markOf(browser);
        assertTaken(browser, mark);
        assertTrue(browser.open("/api/auth/logout"), "the browser is on the start page");

        KeycloakBrowser later = logIn("TEST-user-34", 1);

        HttpResponse<String> answer = later.getFor(mark, NEEDS_MARK);
        assertEquals(409, answer.statusCode());
        assertEquals("other_login", new JsonObject(answer.body()).getString("code"));
        assertTaken(later, markOf(later));
    }

    /** What the page keeps of this login. */
    private static String markOf(KeycloakBrowser browser) throws Exception {
        JsonArray login = person(browser);
        return LoginMark.of(
                new Login(
                        login.getString(0), login.getString(1), Instant.EPOCH, false, null, null));
    }

    private static void assertTaken(KeycloakBrowser browser, String mark) throws Exception {
        assertEquals(200, browser.getFor(mark, NEEDS_MARK).statusCode(), "it is still this login");
    }

    /**
     * This cookie is a login at Keycloak itself, so it gives a new login at the app, with a nonce
     * and the new time. Only the level says that nobody typed a password for it.
     */
    @Test
    void aCopyOfTheCookieOfKeycloakIsNeverFresh() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-21");
        KeycloakBrowser thief = browser.copy();
        thief.forgetTheApp();
        Thread.sleep(TestKeycloak.TOKEN_LIFE.plusSeconds(1));

        logInAgain(browser);
        assertEquals(200, browser.get(ACTION).statusCode(), "the login of the person is fresh");

        assertTrue(thief.open("/api/auth/login"), "Keycloak asks for no password");
        assertRefusedWithANewTime(thief);
    }

    /** Else the person would have no login at all until Keycloak is back. */
    @Test
    void withoutKeycloakTheOldLoginStays() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-17");
        waitUntilTheLoginIsOld();
        // This also renews the token, so the next request needs no Keycloak.
        assertOld(browser);
        wayToKeycloak.accept(TestKeycloak.CLOSED);
        try {
            assertFalse(browser.open(FRESH_LOGIN));
            assertEquals("/welcome", browser.place());
        } finally {
            wayToKeycloak.accept(TestKeycloak.OPEN);
            // The next request must not meet the memory of the fault.
            service.hasAnswered();
        }

        assertEquals(200, browser.get(NEEDS_LOGIN).statusCode());
    }

    private static KeycloakBrowser logIn(String name) throws Exception {
        return logIn(name, 0);
    }

    /** Keycloak takes each code only once. */
    private static KeycloakBrowser logIn(String name, int laterCode) throws Exception {
        KeycloakBrowser browser = KeycloakBrowser.atTheSecondFactor(name, SECRETS);
        assertTrue(browser.send(Map.of("otp", code(laterCode))), "both factors open the app");
        return browser;
    }

    private static void logInAgain(KeycloakBrowser browser) throws Exception {
        assertFalse(browser.open(FRESH_LOGIN));
        assertTrue(browser.asksFor("password"), "a running login at Keycloak is not enough");
        assertEquals(401, browser.copy().get(NEEDS_LOGIN).statusCode(), "the old login has ended");
        assertFalse(browser.send(Map.of("password", config(TestKeycloak.PASSWORD))));
        assertTrue(browser.send(Map.of("otp", code(1))), "the browser is on the start page");
    }

    private static void waitUntilTheLoginIsOld() throws InterruptedException {
        Thread.sleep(TestKeycloak.FRESH.plusSeconds(1));
    }

    private static void assertOld(KeycloakBrowser browser) throws Exception {
        HttpResponse<String> answer = browser.get(ACTION);
        assertEquals(403, answer.statusCode());
        assertEquals("fresh_login_required", new JsonObject(answer.body()).getString("code"));
    }

    /** On a very slow machine the time alone would refuse it, and the test would prove nothing. */
    private static void assertRefusedWithANewTime(KeycloakBrowser browser) throws Exception {
        assertOld(browser);
        Instant now = Instant.now();
        Instant end = timeOf(person(browser)).plus(TestKeycloak.FRESH);
        assertTrue(now.isBefore(end), "the time alone would still be fresh");
    }

    /** The "sub", the "sid" and the time of the login. */
    private static JsonArray person(KeycloakBrowser browser) throws Exception {
        JsonArray login = new JsonArray(TestBrowser.okay(browser.get(PERSON)));
        assertEquals(3, login.size(), "there is a login");
        return login;
    }

    private static Instant timeOf(JsonArray login) {
        return login.getInstant(2);
    }

    private static String code(int later) throws Exception {
        String code = OneTimeCode.of(config(TestKeycloak.KEY), later);
        SECRETS.add(code);
        return code;
    }

    private static String config(String name) {
        return ConfigProvider.getConfig().getValue(name, String.class);
    }
}
