package docvault.stack;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.stack.Browser.Page;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The first login of a new person, a logout, and the next login. All go through the app. The file
 * "login" is the output of create-user.sh.
 */
@Covers({"FR-01", "FR-12", "NFR-11", "NFR-16", "NFR-17"})
class LoginTest {

    private static final String AUTH = "/protocol/openid-connect/auth";

    private static final String[] FOREIGN = {
        "Referer", "https://canary.localhost/", "X-Forwarded-Host", "canary.localhost"
    };

    private static final Pattern APP_STATE = Pattern.compile("\"appState\":\"(\\w+)\"");

    private static final String CALLBACK = Stack.APP + "/api/auth/callback";

    private static final Duration COUNTED = Duration.ofSeconds(1);

    private static final String LOGIN = "/api/auth/login";

    private static final String LOGOUT = "/api/auth/logout";

    private static final String SESSION = "q_session";

    private static final String VERIFIER = "TEST-verifier-".repeat(4);

    @Test
    void theCodesAreThoseOfTheStandard() throws Exception {
        byte[] key = "12345678901234567890".getBytes(US_ASCII);

        // RFC 6238, appendix B: 59 and 1111111109 seconds, the last 6 digits.
        assertEquals("287082", OneTimeCode.at(key, 59 / 30));
        assertEquals("081804", OneTimeCode.at(key, 1111111109 / 30));
    }

    @Test
    void aLoginWithoutPkceIsRefused() throws Exception {
        Map<String, String> request = request();
        request.keySet().removeIf(name -> name.startsWith("code_challenge"));

        try (Browser browser = new Browser()) {
            assertEquals(Page.BACK_WITH_A_CODE, browser.openKeycloak(AUTH, request));
            assertEquals("invalid_request", browser.word("error"));
        }
    }

    /**
     * A foreign address in the request changes nothing: the browser is on the start page after the
     * login and after the logout. ci/test-stack.sh searches the values of the cookies later.
     */
    @Test
    void onlyPasswordAndOneTimeCodeTogetherOpenTheApp() throws Exception {
        String name = Stack.ofLogin("Name");
        String password = Stack.ofLogin("Password");

        try (Browser browser = new Browser()) {
            assertEquals(Page.PASSWORD, browser.openApp(LOGIN, FOREIGN));
            assertFalse(isLoggedIn(browser));
            assertEquals(Page.PASSWORD, enter(browser, name, "TEST-wrong"));
            untilTheFailureIsCounted();
            assertEquals(Page.SET_UP_OF_SECOND_FACTOR, enter(browser, name, password));
            String key = browser.field("totpSecret");
            Map<String, String> setUp =
                    Map.of("totpSecret", key, "totp", OneTimeCode.of(key, 0), "userLabel", "TEST");
            assertEquals(Page.START_OF_THE_APP, browser.send(setUp));
            assertTrue(isLoggedIn(browser));
            Stack.write("cookies", String.join("\n", browser.cookiesOfTheApp().values()) + "\n");
            assertEquals("NO_VAULT", appStateOf(browser));
            String user = userOf(browser);

            assertEquals(Page.ANOTHER, browser.openApp(LOGOUT, "Sec-Fetch-Site", "cross-site"));
            assertEquals(Page.START_OF_THE_APP, browser.openApp(LOGIN), "the login goes on");
            assertEquals(Page.START_OF_THE_APP, browser.openApp(LOGOUT, FOREIGN));
            assertFalse(isLoggedIn(browser));
            assertEquals("ANONYMOUS", appStateOf(browser));

            // The session at Keycloak is over too, so the password is asked again.
            assertEquals(Page.PASSWORD, browser.openApp(LOGIN));
            assertEquals(Page.ONE_TIME_CODE, enter(browser, name, password));
            assertEquals(Page.ONE_TIME_CODE, browser.send(Map.of("otp", wrongCode(key))));
            untilTheFailureIsCounted();
            // Each code works once. Keycloak also takes the next one, so nobody waits 30 seconds.
            String next = OneTimeCode.of(key, 1);
            assertEquals(Page.START_OF_THE_APP, browser.send(Map.of("otp", next)));
            assertTrue(isLoggedIn(browser));
            assertEquals("NO_VAULT", appStateOf(browser));
            assertEquals(user, userOf(browser), "the same person has the same ID");
        }
    }

    private static Map<String, String> request() throws GeneralSecurityException {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(VERIFIER.getBytes(US_ASCII));
        Map<String, String> request = new LinkedHashMap<>();
        request.put("client_id", "docvault-web");
        request.put("response_type", "code");
        request.put("scope", "openid");
        request.put("state", Browser.STATE);
        request.put("redirect_uri", CALLBACK);
        request.put("code_challenge", Base64.getUrlEncoder().withoutPadding().encodeToString(hash));
        request.put("code_challenge_method", "S256");
        return request;
    }

    /** A large cookie comes in parts, with a number behind the name. */
    private static boolean isLoggedIn(Browser browser) {
        return browser.cookiesOfTheApp().keySet().stream()
                .anyMatch(name -> name.startsWith(SESSION));
    }

    private static String appStateOf(Browser browser) throws IOException, InterruptedException {
        browser.openApp("/api/me");
        return group(APP_STATE, browser.text());
    }

    private static Page enter(Browser browser, String name, String password)
            throws IOException, InterruptedException {
        return browser.send(Map.of("username", name, "password", password));
    }

    /**
     * Keycloak 26.7.0 counts a failed login in another thread, after its answer. Until then it
     * refuses each login of this person, also a right one, and no page shows when it is ready. In
     * 4800 tries in CI, 4 right passwords directly after a wrong one were refused, and the next
     * try, at most 9 ms later, was good. A person is never that fast. The whole second also keeps
     * two failures apart: two in one second lock the person for a minute.
     */
    private static void untilTheFailureIsCounted() throws InterruptedException {
        Thread.sleep(COUNTED);
    }

    /** Not the code of one of the times that Keycloak accepts. */
    private static String wrongCode(String key) throws GeneralSecurityException {
        for (String code : new String[] {"000000", "000001", "000002", "000003", "000004"}) {
            boolean isRight = false;
            for (int later = -1; later <= 2; later++) {
                isRight |= code.equals(OneTimeCode.of(key, later));
            }
            if (!isRight) {
                return code;
            }
        }
        throw new AssertionError("four codes cannot be five");
    }

    /**
     * The app has no path that shows the ID of the person yet. This asks Keycloak with the login of
     * this browser for one more code, and changes it into a token as the app does.
     */
    private static String userOf(Browser browser)
            throws IOException, InterruptedException, GeneralSecurityException {
        assertEquals(Page.BACK_WITH_A_CODE, browser.openKeycloak(AUTH, request()));
        String claims = claimsOf(browser.word("code"));
        String user = group(Pattern.compile("\"sub\":\"([^\"]+)\""), claims);
        assertAll(
                () -> assertTrue(claims.contains("\"iss\":\"" + Stack.REALM + "\"")),
                () -> assertTrue(claims.contains("\"aud\":\"docvault-web\"")),
                // The service ends a login by its "sid" and asks how old it is.
                () -> assertTrue(claims.contains("\"sid\":\"")),
                () -> assertTrue(claims.contains("\"auth_time\":")),
                () -> assertFalse(user.isBlank()));
        return user;
    }

    /** What the ID token for this code says. */
    private static String claimsOf(String code)
            throws IOException, InterruptedException, GeneralSecurityException {
        Map<String, String> fields =
                Map.of(
                        "grant_type",
                        "authorization_code",
                        "client_id",
                        "docvault-web",
                        "client_secret",
                        Stack.file("secrets/oidc_web").strip(),
                        "redirect_uri",
                        CALLBACK,
                        "code_verifier",
                        VERIFIER,
                        "code",
                        code);
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(Stack.REALM + "/protocol/openid-connect/token"))
                        .timeout(Stack.LIMIT)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(BodyPublishers.ofString(Browser.form(fields)))
                        .build();
        HttpResponse<String> answer;
        try (HttpClient client = Stack.client()) {
            answer = client.send(request, BodyHandlers.ofString());
        }
        assertEquals(200, answer.statusCode());

        Pattern middle = Pattern.compile("\"id_token\":\"[^.\"]+\\.([^.\"]+)\\.");
        String token = group(middle, answer.body());
        return new String(Base64.getUrlDecoder().decode(token), UTF_8);
    }

    private static String group(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        assertTrue(matcher.find(), () -> "nothing fits " + pattern);
        return matcher.group(1);
    }
}
