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
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The first login of a new person and the one after it. The app has no login yet, so this test does
 * what the app will do with the code. The file "login" is the output of create-user.sh.
 */
@Covers({"FR-12", "NFR-16"})
class LoginTest {

    private static final String CALLBACK = Stack.APP + "/api/auth/callback";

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
            assertEquals(
                    Page.BACK_AT_THE_APP, browser.open("/protocol/openid-connect/auth", request));
            assertEquals("invalid_request", browser.word("error"));
        }
    }

    @Test
    void onlyPasswordAndOneTimeCodeTogetherOpenTheApp() throws Exception {
        String name = ofLogin("Name");
        String password = ofLogin("Password");

        String key;
        String user;
        try (Browser browser = new Browser()) {
            assertEquals(Page.PASSWORD, login(browser));
            assertEquals(Page.PASSWORD, enter(browser, name, "TEST-wrong"));
            assertEquals(Page.SET_UP_OF_SECOND_FACTOR, enter(browser, name, password));
            key = browser.field("totpSecret");
            Map<String, String> setUp =
                    Map.of("totpSecret", key, "totp", OneTimeCode.of(key, 0), "userLabel", "TEST");
            assertEquals(Page.BACK_AT_THE_APP, browser.send(setUp));
            user = userOf(browser.word("code"));
        }

        try (Browser browser = new Browser()) {
            assertEquals(Page.PASSWORD, login(browser));
            assertEquals(Page.ONE_TIME_CODE, enter(browser, name, password));
            assertEquals(Page.ONE_TIME_CODE, browser.send(Map.of("otp", wrongCode(key))));
            // Each code works once. Keycloak also takes the next one, so nobody waits 30 seconds.
            String next = OneTimeCode.of(key, 1);
            assertEquals(Page.BACK_AT_THE_APP, browser.send(Map.of("otp", next)));
            assertEquals(user, userOf(browser.word("code")), "the same person has the same ID");
        }
    }

    private static String ofLogin(String name) throws IOException {
        return group(Pattern.compile("(?m)^" + name + ": +(\\S+)$"), Stack.file("login"));
    }

    private static Map<String, String> request() throws GeneralSecurityException {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(VERIFIER.getBytes(US_ASCII));
        Map<String, String> request = new LinkedHashMap<>();
        request.put("client_id", "docvault-web");
        request.put("response_type", "code");
        request.put("scope", "openid");
        request.put("state", "TEST-state");
        request.put("redirect_uri", CALLBACK);
        request.put("code_challenge", Base64.getUrlEncoder().withoutPadding().encodeToString(hash));
        request.put("code_challenge_method", "S256");
        return request;
    }

    private static Page login(Browser browser)
            throws IOException, InterruptedException, GeneralSecurityException {
        return browser.open("/protocol/openid-connect/auth", request());
    }

    private static Page enter(Browser browser, String name, String password)
            throws IOException, InterruptedException {
        return browser.send(Map.of("username", name, "password", password));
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

    /** Changes the code into a token, as the app will do, and reads the ID of the person. */
    private static String userOf(String code)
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
        String claims = new String(Base64.getUrlDecoder().decode(token), UTF_8);
        String user = group(Pattern.compile("\"sub\":\"([^\"]+)\""), claims);
        assertAll(
                () -> assertTrue(claims.contains("\"iss\":\"" + Stack.REALM + "\"")),
                () -> assertTrue(claims.contains("\"aud\":\"docvault-web\"")),
                () -> assertFalse(user.isBlank()));
        return user;
    }

    private static String group(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        assertTrue(matcher.find(), () -> "nothing fits " + pattern);
        return matcher.group(1);
    }
}
