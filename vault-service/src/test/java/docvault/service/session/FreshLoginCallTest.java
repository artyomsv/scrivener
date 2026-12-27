package docvault.service.session;

import static docvault.service.session.RequestSessionTest.OPEN;
import static docvault.service.session.RequestSessionTest.activate;
import static docvault.service.session.RequestSessionTest.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.TestVaults;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The path of a fresh login, and the vault session after it (docs/spec/01, section 12.2). The real
 * Keycloak is in KeycloakFreshLoginTest.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-16", "NFR-16"})
class FreshLoginCallTest {

    private static final String LOGIN = "/api/auth/login";
    private static final String FRESH_LOGIN = LOGIN + "?prompt=login";
    private static final String ACTION = "/api/test/login/fresh";
    private static final String PASSWORD = ", \"acr\": \"1\"";
    private static final String VAULT_COOKIE = "__Host-docvault";

    private static final Duration OLD = Duration.ofMinutes(6);
    private static final Duration FRESH = Duration.ofMinutes(4);

    private static TestVaults users;

    @Inject OpenVaults vaults;

    private String user;

    @BeforeAll
    static void connect() {
        users = new TestVaults();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @BeforeEach
    void makeAVault() {
        user = users.add();
        activate(users, user);
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @Test
    void onlyAFreshLoginPermitsTheAction() throws Exception {
        assertEquals(200, logIn("TEST-sid", FRESH).get(ACTION).statusCode());
        assertRefused(403, "fresh_login_required", logIn("TEST-sid", OLD).get(ACTION));

        TestBrowser withoutTime =
                TestBrowser.open().logIn(TestBrowser.person(user, "TEST-sid") + PASSWORD, "");
        assertRefused(403, "fresh_login_required", withoutTime.get(ACTION));
    }

    /** Keycloak says "0" when its own cookie was enough. The time is then the one of before. */
    @Test
    void aNewLoginWithoutThePasswordIsNotFresh() throws Exception {
        String claims = TestBrowser.person(user, "TEST-sid") + authTime(FRESH);
        for (String level : List.of("", ", \"acr\": \"0\"", ", \"acr\": \"TEST\"")) {
            TestBrowser browser = TestBrowser.open().logIn(claims + level, "");

            assertRefused(403, "fresh_login_required", browser.get(ACTION));
            assertEquals(FRESH_LOGIN, locationOf(browser.get(FRESH_LOGIN)), "it asks again");
        }
    }

    @Test
    void anOldLoginEndsAndTheSamePathComesAgain() throws Exception {
        HttpResponse<String> answer = logIn("TEST-sid", OLD).get(FRESH_LOGIN);

        assertEquals(302, answer.statusCode());
        assertEquals(FRESH_LOGIN, locationOf(answer));
        List<String> cookies = answer.headers().allValues("Set-Cookie");
        assertTrue(
                cookies.stream()
                        .anyMatch(cookie ->
                                cookie.startsWith("q_session=;")
                                        && cookie.contains("Max-Age=0")
                                        && cookie.contains("Path=/api")),
                "the browser deletes the login cookie");
        assertEquals(List.of(), SessionCall.vaultCookies(answer));
    }

    @Test
    void theLanguageStaysWhenTheOldLoginEnds() throws Exception {
        for (String language : List.of("de", "en")) {
            String path = FRESH_LOGIN + "&ui_locales=" + language;

            assertEquals(path, locationOf(logIn("TEST-sid", OLD).get(path)));
            assertStays(logIn("TEST-sid", FRESH).get(path));
        }
    }

    /** Keycloak was asked a short time ago, or the person opens the address again. */
    @Test
    void aFreshLoginGoesToTheStartPage() throws Exception {
        assertStays(logIn("TEST-sid", FRESH).get(FRESH_LOGIN));
    }

    @Test
    void withoutThePromptAnOldLoginStays() throws Exception {
        assertStays(logIn("TEST-sid", OLD).get(LOGIN));
        assertStays(logIn("TEST-sid", OLD).get(LOGIN, "Sec-Fetch-Site", "cross-site"));
        assertStays(logIn("TEST-sid", OLD).get(LOGIN + "?ui_locales=de"));
    }

    /** Else each web page could end the login of a person. */
    @Test
    void anotherSiteCannotEndTheLogin() throws Exception {
        TestBrowser browser = logIn("TEST-sid", OLD);

        for (String path : List.of(FRESH_LOGIN, FRESH_LOGIN + "&ui_locales=de")) {
            HttpResponse<String> answer = browser.get(path, "Sec-Fetch-Site", "cross-site");

            assertRefused(403, "origin_refused", answer);
            assertEquals(List.of(), answer.headers().allValues("Set-Cookie"));
        }
        assertEquals(302, browser.get(FRESH_LOGIN, "Sec-Fetch-Site", "same-origin").statusCode());
    }

    /** The end of the old login is only at the app. It is no logout, so the vault stays open. */
    @Test
    void withTheSameSidTheVaultSessionGoesOn() throws Exception {
        String cookie = openTheVault("TEST-sid");
        SessionRow session = SessionRow.of(users, user).getFirst();
        TestBrowser before = logIn("TEST-sid", OLD);
        before.keep(VAULT_COOKIE, cookie);

        HttpResponse<String> answer = before.get(FRESH_LOGIN);

        assertEquals(FRESH_LOGIN, locationOf(answer));
        assertEquals(List.of(session.id()), idsOfTheSessions());
        assertEquals(Set.of(new VaultId(session.vault())), vaults.openNow());
        assertEquals(List.of(), SessionCall.vaultCookies(answer));

        TestBrowser after = logIn("TEST-sid", Duration.ZERO);
        after.keep(VAULT_COOKIE, cookie);
        assertEquals(200, after.get(OPEN).statusCode());
        assertEquals(List.of(session.id()), idsOfTheSessions());
        assertTrue(
                SessionLog.of(users, user).stream()
                        .noneMatch(line -> line.startsWith("VAULT_LOCKED")));
    }

    /** The browser stops at the start page, and the action still asks for a fresh login. */
    @Test
    void anOldTimeFromKeycloakMakesNoLoop() throws Exception {
        String claims = TestBrowser.person(user, "TEST-sid") + timeOf(OLD);
        TestBrowser browser = TestBrowser.open();
        assertTrue(locationOf(browser.get(FRESH_LOGIN)).contains("prompt=login"));

        browser.logInAt(FRESH_LOGIN, claims, "");

        assertEquals("/", locationOf(browser.get("/api/auth/callback")));
        assertRefused(403, "fresh_login_required", browser.get(ACTION));
    }

    private List<UUID> idsOfTheSessions() {
        return SessionRow.of(users, user).stream().map(SessionRow::id).toList();
    }

    @Test
    void withAnotherSidTheOldVaultSessionEnds() throws Exception {
        String cookie = openTheVault("TEST-sid");
        String session = SessionRow.of(users, user).getFirst().id().toString();
        TestBrowser after = logIn("TEST-other-sid", Duration.ZERO);
        after.keep(VAULT_COOKIE, cookie);

        assertRefused(423, "vault_locked", after.get(OPEN));

        assertEquals(List.of(), SessionRow.of(users, user));
        assertTrue(SessionLog.of(users, user).contains("VAULT_LOCKED LOGIN_CHANGED " + session));
        assertEquals(200, after.get(ACTION).statusCode(), "the new login itself is fine");
    }

    private TestBrowser logIn(String sid, Duration age) throws Exception {
        return TestBrowser.open().logIn(TestBrowser.person(user, sid) + timeOf(age), "");
    }

    private static String timeOf(Duration age) {
        return authTime(age) + PASSWORD;
    }

    private static String authTime(Duration age) {
        return ", \"auth_time\": " + Instant.now().minus(age).getEpochSecond();
    }

    /** The value of the vault cookie. The login before it is old. */
    private String openTheVault(String sid) throws Exception {
        HttpResponse<String> answer =
                logIn(sid, OLD)
                        .send(
                                "POST",
                                SessionProbe.PATH,
                                "",
                                "X-Docvault-Request",
                                "1",
                                "Origin",
                                "https://localhost:8443");
        return SessionCall.valueOf(SessionCall.started(answer));
    }

    private static void assertStays(HttpResponse<String> answer) {
        assertEquals(302, answer.statusCode());
        assertEquals("/", locationOf(answer));
        assertEquals(List.of(), answer.headers().allValues("Set-Cookie"));
    }

    private static String locationOf(HttpResponse<String> answer) {
        return answer.headers().firstValue("Location").orElseThrow();
    }
}
