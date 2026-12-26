package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestTokenKey;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The login paths for somebody without a login. stack-tests has a real login. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-01", "NFR-11", "NFR-17"})
class LoginPathsTest {

    private static final String LOGIN = "/api/auth/login";
    private static final String CALLBACK = "/api/auth/callback";
    private static final String LOGOUT = "/api/auth/logout";

    private TestApi api;

    @BeforeEach
    void connect() {
        api = new TestApi();
    }

    @ParameterizedTest
    @ValueSource(strings = {LOGIN, TestPaths.CLOSED})
    void aScriptWithoutALoginGets499AndNoRedirect(String path) throws Exception {
        HttpResponse<String> response =
                api.send(api.request("GET", path, "").header("X-Requested-With", "JavaScript"));

        assertEquals(499, response.statusCode());
        assertTrue(response.headers().firstValue("Location").isEmpty());
        assertEquals("OIDC", TestApi.header(response, "WWW-Authenticate"));
        TestApi.assertHeaders(response);
    }

    /** Only the login path leads to Keycloak. */
    @Test
    void eachOtherPathWithoutALoginGets401() throws Exception {
        HttpResponse<String> response = api.get(TestPaths.CLOSED);

        assertEquals(401, response.statusCode());
        assertTrue(response.headers().firstValue("Location").isEmpty());
        TestApi.assertHeaders(response);
    }

    @Test
    void anOpenPathDoesNotReadABrokenLoginCookie() throws Exception {
        HttpRequest.Builder request = api.request("GET", "/api/public-config", "");

        assertEquals(
                200, api.send(request.header("Cookie", "q_session=CANARY-value")).statusCode());
    }

    @Test
    void theLoginSendsTheBrowserToKeycloakWithPkce() throws Exception {
        HttpResponse<String> response = api.get(LOGIN);

        Map<String, String> query = queryOfKeycloak(response);
        assertAll(
                () -> assertEquals("code", query.get("response_type")),
                () -> assertEquals("docvault-web", query.get("client_id")),
                () -> assertEquals("S256", query.get("code_challenge_method")),
                () -> assertFalse(query.get("code_challenge").isEmpty()),
                () -> assertFalse(query.containsKey("prompt")),
                () -> assertFalse(query.containsKey("ui_locales")),
                () ->
                        assertEquals(
                                "https://localhost:" + TestApi.PORT + CALLBACK,
                                query.get("redirect_uri")));
        TestApi.assertHeaders(response);
    }

    @Test
    void eachLoginHasItsOwnNonce() throws Exception {
        String first = queryOfKeycloak(api.get(LOGIN)).get("nonce");
        String second = queryOfKeycloak(api.get(LOGIN)).get("nonce");

        assertNotNull(first);
        assertNotNull(second);
        assertNotEquals(first, second);
    }

    /** Between the login and the callback, the cookie has the state, the nonce and the verifier. */
    @Test
    void theCookieIsOnlyForTheApiAndNotForScripts() throws Exception {
        String cookie = stateCookie(api.get(LOGIN));

        assertAll(
                () -> assertTrue(cookie.contains("; Path=/api;"), cookie),
                () -> assertTrue(cookie.contains("; HTTPOnly"), cookie),
                () -> assertTrue(cookie.contains("; Secure"), cookie),
                () -> assertTrue(cookie.contains("; SameSite=Lax"), cookie));
    }

    @Test
    void aFreshLoginReachesKeycloak() throws Exception {
        assertEquals("login", queryOfKeycloak(api.get(LOGIN + "?prompt=login")).get("prompt"));
    }

    /** Else Keycloak shows the language of the browser and not the one of the app. */
    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void theLanguageReachesKeycloak(String language) throws Exception {
        Map<String, String> usual = queryOfKeycloak(api.get(LOGIN + "?ui_locales=" + language));
        Map<String, String> fresh =
                queryOfKeycloak(api.get(LOGIN + "?prompt=login&ui_locales=" + language));

        assertAll(
                () -> assertEquals(language, usual.get("ui_locales")),
                () -> assertFalse(usual.containsKey("prompt")),
                () -> assertEquals(language, fresh.get("ui_locales")),
                () -> assertEquals("login", fresh.get("prompt")));
    }

    /** No name and no header changes where the browser goes. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                LOGIN + "?redirect_uri=https://canary.localhost",
                LOGIN + "?target=/CANARY-",
                LOGIN + "?prompt=none",
                LOGIN + "?prompt=login&prompt=login",
                LOGIN + "?prompt=login&target=/CANARY-",
                LOGIN + "?ui_locales=",
                LOGIN + "?ui_locales=fr",
                LOGIN + "?ui_locales=DE",
                LOGIN + "?ui_locales=de%20en",
                LOGIN + "?ui_locales=de&ui_locales=en",
                LOGIN + "?ui_locales=de&prompt=login",
                LOGIN + "?ui_locales=de&target=/CANARY-",
                LOGIN + "?ui%5Flocales=de",
                LOGIN + "?kc_locale=de",
                LOGOUT + "?ui_locales=de",
                LOGOUT + "?post_logout_redirect_uri=https://canary.localhost",
                LOGOUT + "?prompt=login"
            })
    void anotherParameterIsRefused(String path) throws Exception {
        TestApi.assertRefused(ErrorCode.MALFORMED_REQUEST, api.get(path));
    }

    @ParameterizedTest
    @CsvSource({
        "Referer, https://canary.localhost/",
        "Origin, https://canary.localhost",
        "X-Forwarded-Host, canary.localhost",
        "Forwarded, host=canary.localhost"
    })
    void aForeignAddressInAHeaderChangesNothing(String name, String value) throws Exception {
        HttpResponse<String> response = api.send(api.request("GET", LOGIN, "").header(name, value));

        assertEquals(
                "https://localhost:" + TestApi.PORT + CALLBACK,
                queryOfKeycloak(response).get("redirect_uri"));
    }

    /** The login page was open too long, or somebody opens an old address. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                CALLBACK,
                CALLBACK + "?state=CANARY-state&code=CANARY-code",
                CALLBACK + "?error=access_denied&state=CANARY-state",
                LOGOUT
            })
    void withoutALoginTheBrowserGoesToTheStartPage(String path) throws Exception {
        assertAtTheStartPage(api.get(path));
    }

    @Test
    void aCodeThatKeycloakRefusesLeadsToTheStartPage() throws Exception {
        HttpResponse<String> login = api.get(LOGIN);
        String state = queryOfKeycloak(login).get("state");
        String cookie = stateCookie(login).split(";", 2)[0];

        HttpResponse<String> back =
                api.send(
                        api.request("GET", CALLBACK + "?code=CANARY-code&state=" + state, "")
                                .header("Cookie", cookie));

        assertAtTheStartPage(back);
        assertFalse(back.headers().toString().contains("CANARY-"), () -> back.headers().toString());
    }

    /** FreshLogins trusts the nonce, so it must be the one of this login. */
    @Test
    void aTokenWithAnotherNonceIsRefused() throws Exception {
        HttpResponse<String> login = api.get(LOGIN);
        String right = queryOfKeycloak(login).get("nonce");

        assertEquals(
                "https://localhost:" + TestApi.PORT + CALLBACK,
                TestApi.header(backWith(login, right), "Location"));
        assertAtTheStartPage(backWith(api.get(LOGIN), right));
    }

    private HttpResponse<String> backWith(HttpResponse<String> login, String nonce)
            throws IOException, InterruptedException {
        String person = TestBrowser.person("TEST-user", "TEST-sid");
        String code = TestTokenKey.code(person + ", \"nonce\": \"" + nonce + "\"", person);
        String path = CALLBACK + "?code=" + code + "&state=";
        return api.send(
                api.request("GET", path + queryOfKeycloak(login).get("state"), "")
                        .header("Cookie", stateCookie(login).split(";", 2)[0]));
    }

    /** Keycloak answers, so the page must not say that it does not. */
    @Test
    void aBrokenCookieAtTheCallbackLeadsToTheStartPage() throws Exception {
        HttpResponse<String> login = api.get(LOGIN);
        String state = queryOfKeycloak(login).get("state");
        String cookie = stateCookie(login).split("=", 2)[0] + "=" + state + "|CANARY-value";

        assertAtTheStartPage(
                api.send(
                        api.request("GET", CALLBACK + "?code=CANARY-code&state=" + state, "")
                                .header("Cookie", cookie)));
        assertEquals(200, api.get("/api/me").statusCode());
    }

    @Test
    void aLogoutFromAnotherSiteIsRefused() throws Exception {
        HttpResponse<String> response = logoutFrom("cross-site");
        TestApi.assertRefused(ErrorCode.ORIGIN_REFUSED, response);
        assertTrue(response.headers().firstValue("Set-Cookie").isEmpty(), "no cookie is deleted");
    }

    @ParameterizedTest
    @ValueSource(strings = {"same-origin", "same-site", "none"})
    void aLogoutFromTheAppIsPermitted(String site) throws Exception {
        HttpResponse<String> response = logoutFrom(site);
        assertAtTheStartPage(response);
        String cookie = TestApi.header(response, "Set-Cookie");
        assertAll(
                () -> assertTrue(cookie.startsWith("__Host-docvault=; Max-Age=0;"), cookie),
                () -> assertTrue(cookie.contains("; Path=/;"), cookie),
                () -> assertTrue(cookie.contains("; Secure"), cookie),
                () -> assertTrue(cookie.contains("; HTTPOnly"), cookie),
                () -> assertTrue(cookie.contains("; SameSite=Strict"), cookie));
    }

    @ParameterizedTest
    @ValueSource(strings = {LOGIN, CALLBACK, LOGOUT})
    void onlyGetIsPermitted(String path) throws Exception {
        for (String method : new String[] {"POST", "PUT", "DELETE", "OPTIONS"}) {
            TestApi.assertRefused(
                    ErrorCode.METHOD_NOT_ALLOWED, api.send(api.request(method, path, "")));
        }
    }

    /** Quarkus knows this path, but nothing of us ends a vault session there yet. */
    @Test
    void theBackChannelIsClosed() throws Exception {
        TestApi.assertRefused(
                ErrorCode.NOT_FOUND,
                api.send(api.request("POST", "/api/auth/backchannel-logout", "")));
    }

    private HttpResponse<String> logoutFrom(String site) throws IOException, InterruptedException {
        return api.send(api.request("GET", LOGOUT, "").header("Sec-Fetch-Site", site));
    }

    private static void assertAtTheStartPage(HttpResponse<String> response) {
        assertEquals(302, response.statusCode());
        assertEquals("/", TestApi.header(response, "Location"));
        assertTrue(response.headers().firstValue("WWW-Authenticate").isEmpty());
        assertEquals("", response.body());
        TestApi.assertHeaders(response);
    }

    private static Map<String, String> queryOfKeycloak(HttpResponse<String> response) {
        assertEquals(302, response.statusCode());
        URI address = URI.create(TestApi.header(response, "Location"));
        String issuer = ConfigProvider.getConfig().getValue("docvault.login.url", String.class);
        assertEquals(issuer + "/auth", address.toString().split("\\?", 2)[0]);
        return Arrays.stream(address.getRawQuery().split("&", -1))
                .map(part -> part.split("=", 2))
                .collect(
                        Collectors.toMap(
                                part -> part[0],
                                part -> URLDecoder.decode(part[1], StandardCharsets.UTF_8)));
    }

    private static String stateCookie(HttpResponse<String> response) {
        return response.headers().allValues("Set-Cookie").stream()
                .filter(cookie -> cookie.startsWith("q_auth"))
                .findFirst()
                .orElseThrow();
    }
}
