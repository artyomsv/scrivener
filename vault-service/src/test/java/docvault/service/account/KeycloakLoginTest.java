package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import io.quarkus.oidc.SecurityEvent;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * T-SES-11: the app with the real Keycloak. The first login, a wrong password and a wrong one-time
 * code are in LoginTest of stack-tests, and the cases without any login in NeededStateTest. No
 * message of an assertion holds a value of a login.
 */
@QuarkusTest
@WithTestResource(TestKeycloak.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-01", "FR-12", "NFR-11", "NFR-16"})
class KeycloakLoginTest {

    private static final String LOGIN = "/api/auth/login";
    private static final String LOGOUT = "/api/auth/logout";
    private static final String PROBE = "/api/test/login";
    private static final String NEEDS = "/api/test-needs/";

    /** Each needs another state, and each stands for data of a person. */
    private static final List<String> CLOSED = List.of("login", "vault", "open", "editor");

    private static final Set<String> SECRETS = ConcurrentHashMap.newKeySet();

    /** Shaped like a secret and like a token. The search must find both. */
    private static final String PLANTED = "CANARY-planted-secret";

    private static final String PLANTED_TOKEN = "eyJTESTTEST.TEST";

    private final HeldOutput output = new HeldOutput();

    @Inject LoginEvents events;

    /** TestKeycloak sets it. It changes who answers at the address of Keycloak. */
    Consumer<String> wayToKeycloak;

    @BeforeEach
    void start() throws Exception {
        events.clear();
        SECRETS.addAll(List.of(config(TestKeycloak.PASSWORD), config(TestKeycloak.KEY)));
        SECRETS.add(Files.readString(Path.of(config("docvault.login.secret-file"))));
        output.start();
    }

    @AfterEach
    void noSecretIsInTheOutput() {
        System.out.println(PLANTED + " " + PLANTED_TOKEN);
        String text = output.end();

        assertEquals(2, HeldOutput.secretsIn(text, Set.of(PLANTED)), "the search finds secrets");
        assertTrue(text.contains("\"route\""), "the log of the service is a part of the output");
        assertEquals(1, HeldOutput.secretsIn(text, SECRETS), "only the planted token is there");
        System.out.print(text.replace(PLANTED_TOKEN, ""));
    }

    @Test
    void theIdTokenHasSidAndAuthTime() throws Exception {
        Instant before = Instant.now().minusSeconds(1);

        Person person = person(logIn("TEST-user-1"));

        boolean isFresh = !person.at().isBefore(before) && !person.at().isAfter(Instant.now());
        assertEquals(
                "sub: yes, sid: yes, auth_time: yes",
                "sub: %s, sid: %s, auth_time: %s"
                        .formatted(
                                word(!person.sub().isBlank()),
                                word(!person.sid().isBlank()),
                                word(isFresh)));
    }

    @Test
    void thePasswordAloneOpensNothing() throws Exception {
        KeycloakBrowser browser = atTheSecondFactor("TEST-user-2");

        assertClosed(browser);
        assertFalse(browser.open(LOGIN));
        assertClosed(browser);
    }

    @Test
    void onlyTheRoleOpensAPathOfEditors() throws Exception {
        KeycloakBrowser user = logIn("TEST-user-3");
        assertOpen(user);
        assertRefused(403, "role_missing", user.get(NEEDS + "editor"));

        assertEquals(NeedsProbe.DATA, TestBrowser.okay(logIn("TEST-editor").get(NEEDS + "editor")));
    }

    /** Keycloak takes a refresh token only once, but two tabs send the same one. */
    @Test
    void anEndedTokenIsRenewedAlsoForTwoRequestsAtTheSameTime() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-4");
        Person before = person(browser);
        KeycloakBrowser otherTab = browser.copy();
        waitUntilTheTokenHasEnded();

        CyclicBarrier start = new CyclicBarrier(2);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            List<Future<HttpResponse<String>>> answers = new ArrayList<>();
            for (KeycloakBrowser tab : List.of(browser, otherTab)) {
                answers.add(
                        threads.submit(() -> {
                            start.await();
                            return tab.get(NEEDS + "login");
                        }));
            }
            for (Future<HttpResponse<String>> answer : answers) {
                assertEquals(NeedsProbe.DATA, TestBrowser.okay(answer.get()));
            }
        }

        assertTrue(events.has(SecurityEvent.Type.OIDC_SESSION_EXPIRED_AND_REFRESHED));
        assertOpen(browser);
        assertTrue(before.equals(person(browser)), "it is still the same login");
    }

    @Test
    void aLogoutAfterTheEndOfTheTokenEndsBothSessions() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-5");
        Person person = person(browser);
        waitUntilTheTokenHasEnded();

        assertTrue(browser.open(LOGOUT), "the browser is on the start page");

        assertTrue(events.has(SecurityEvent.Type.OIDC_LOGOUT_RP_INITIATED_SESSION_EXPIRED));
        List<LoginEnded> expected = List.of(new LoginEnded(person.sub(), person.sid()));
        assertTrue(expected.equals(events.ended()), "one event with the person and the login");
        assertClosed(browser);
        assertFalse(browser.open(LOGIN));
        assertTrue(browser.asksFor("password"), "the login at Keycloak has ended too");
    }

    /**
     * The logout comes shortly before the end of the token. The cookie of a thief: Keycloak does
     * not renew it after the logout of the person.
     */
    @Test
    void anEndedTokenOpensNothingAfterTheLogout() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-6");
        KeycloakBrowser thief = browser.copy();
        assertTrue(browser.open(LOGOUT));
        assertClosed(browser);
        waitUntilTheTokenHasEnded();

        assertClosed(thief);
    }

    @Test
    void withoutKeycloakAnEndedTokenIsNoLogout() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-7");
        wayToKeycloak.accept(TestKeycloak.CLOSED);
        try {
            assertOpen(browser);
            waitUntilTheTokenHasEnded();
            for (String path : CLOSED) {
                assertNoLoginService(browser.get(NEEDS + path));
            }
            assertNoLoginService(browser.get(PROBE));
            assertNoLoginService(browser.get(LOGIN));
            wayToKeycloak.accept(TestKeycloak.WRONG);
            assertNoLoginService(browser.get(NEEDS + "login"));
        } finally {
            wayToKeycloak.accept(TestKeycloak.OPEN);
        }

        assertOpen(browser);
    }

    @Test
    void aFreshLoginHasANewTimeAndTheSameSid() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-8");
        Person before = person(browser);
        browser.forgetTheApp();
        // "auth_time" has whole seconds.
        Thread.sleep(Duration.ofMillis(1_100));

        assertFalse(browser.open(LOGIN + "?prompt=login"));
        assertTrue(browser.asksFor("password"), "a running login at Keycloak is not enough");
        assertFalse(browser.send(Map.of("password", config(TestKeycloak.PASSWORD))));
        assertTrue(browser.send(Map.of("otp", code(1))));

        Person after = person(browser);
        assertTrue(after.at().isAfter(before.at()), "the time of the login is new");
        assertTrue(after.sub().equals(before.sub()), "it is the same person");
        assertTrue(after.sid().equals(before.sid()), "the sid is the same");
    }

    // holds content
    private record Person(String sub, String sid, Instant at) {

        @Override
        public String toString() {
            return "Person";
        }
    }

    private static Person person(KeycloakBrowser browser) throws Exception {
        JsonArray login = new JsonArray(TestBrowser.okay(browser.get(PROBE)));
        assertEquals(3, login.size(), "the ID token has sub and sid");
        return new Person(login.getString(0), login.getString(1), login.getInstant(2));
    }

    private KeycloakBrowser logIn(String name) throws Exception {
        KeycloakBrowser browser = atTheSecondFactor(name);
        assertTrue(browser.send(Map.of("otp", code(0))), "both factors open the app");
        return browser;
    }

    private static KeycloakBrowser atTheSecondFactor(String name) throws Exception {
        Path certificate = Path.of(config("docvault.tls.certificate"));
        KeycloakBrowser browser =
                new KeycloakBrowser(TestCertificate.clientFor(certificate), SECRETS);
        assertFalse(browser.open(LOGIN));
        assertTrue(browser.asksFor("password"));
        assertFalse(
                browser.send(Map.of("username", name, "password", config(TestKeycloak.PASSWORD))));
        assertTrue(browser.asksFor("otp"), "the password alone is not enough");
        return browser;
    }

    private static String code(int later) throws Exception {
        String code = OneTimeCode.of(config(TestKeycloak.KEY), later);
        SECRETS.add(code);
        return code;
    }

    /** The template has 5 minutes, TestKeycloak only some seconds. */
    private static void waitUntilTheTokenHasEnded() throws InterruptedException {
        Thread.sleep(TestKeycloak.TOKEN_LIFE.plusSeconds(1));
    }

    private static void assertOpen(KeycloakBrowser browser) throws Exception {
        assertEquals(NeedsProbe.DATA, TestBrowser.okay(browser.get(NEEDS + "login")));
    }

    /** Each path gets the same cookies, because the first refusal deletes them. */
    private static void assertClosed(KeycloakBrowser browser) throws Exception {
        for (String path : CLOSED) {
            HttpResponse<String> answer = browser.copy().get(NEEDS + path);
            assertEquals(401, answer.statusCode(), path);
            assertEquals("", answer.body(), path);
        }
        assertEquals("[]", TestBrowser.okay(browser.copy().get(PROBE)));
    }

    private static void assertNoLoginService(HttpResponse<String> answer) {
        assertRefused(503, "login_service_unavailable", answer);
    }

    private static void assertRefused(int status, String code, HttpResponse<String> answer) {
        assertEquals(status, answer.statusCode());
        assertEquals(code, new JsonObject(answer.body()).getString("code"));
    }

    private static String word(boolean isThere) {
        return isThere ? "yes" : "no";
    }

    private static String config(String name) {
        return ConfigProvider.getConfig().getValue(name, String.class);
    }
}
