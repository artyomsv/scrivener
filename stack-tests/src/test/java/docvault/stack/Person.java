package docvault.stack;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.stack.Browser.Page;
import java.io.IOException;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.security.GeneralSecurityException;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The person of create-user.sh, who makes a vault, locks it, opens it again and logs out. The
 * unlock key is a marker, so a search can look for it.
 */
final class Person {

    /** 32 bytes, as each unlock key has. */
    static final Marker KEY = Marker.fresh("code-key");

    private static final String VAULT_COOKIE = "__Host-docvault";

    private static final String KIND = "\"VAULT_CODE\"";

    private static final Pattern ID = Pattern.compile("\"id\":\"([^\"]+)\"");

    private static final Pattern APP_STATE = Pattern.compile("\"appState\":\"(\\w+)\"");

    private final Browser browser;

    private Person(Browser browser) {
        this.browser = browser;
    }

    /** Uses the key three times: to enrol it, to test it and to unlock. */
    static void useAVault() throws IOException, InterruptedException, GeneralSecurityException {
        assertEquals(32, KEY.text().getBytes(US_ASCII).length);
        try (Browser browser = new Browser()) {
            new Person(browser).useIt();
        }
    }

    private void useIt() throws IOException, InterruptedException, GeneralSecurityException {
        String secondFactor = firstLogin();
        makeAVaultWithACode();
        assertEquals("OPEN", appState());

        String oldCookie = vaultCookie();
        assertEquals(204, post("/api/vault/lock", "{\"scope\":\"THIS\"}"));
        browser.keepForTheApp(VAULT_COOKIE, oldCookie);
        assertEquals("LOCKED", appState(), "the old cookie opens nothing");

        useTheKey("{\"purpose\":\"UNLOCK\",\"methodKind\":" + KIND + "}");
        assertEquals("OPEN", appState());

        oldCookie = vaultCookie();
        assertEquals(Page.START_OF_THE_APP, browser.openApp("/api/auth/logout"));
        assertEquals("ANONYMOUS", appState());
        nextLogin(secondFactor);
        browser.keepForTheApp(VAULT_COOKIE, oldCookie);
        assertEquals("LOCKED", appState(), "the vault does not open with the next login");
    }

    /** Gives the key of the second factor. */
    private String firstLogin() throws IOException, InterruptedException, GeneralSecurityException {
        assertEquals(Page.PASSWORD, browser.openApp("/api/auth/login"));
        assertEquals(Page.SET_UP_OF_SECOND_FACTOR, enterThePassword());
        String key = browser.field("totpSecret");
        assertEquals(
                Page.START_OF_THE_APP,
                browser.send(
                        Map.of(
                                "totpSecret",
                                key,
                                "totp",
                                OneTimeCode.of(key, 0),
                                "userLabel",
                                "TEST")));
        assertEquals("NO_VAULT", appState());
        return key;
    }

    /** Each code works once, so this is the next one. */
    private void nextLogin(String secondFactor)
            throws IOException, InterruptedException, GeneralSecurityException {
        assertEquals(Page.PASSWORD, browser.openApp("/api/auth/login"));
        assertEquals(Page.ONE_TIME_CODE, enterThePassword());
        assertEquals(
                Page.START_OF_THE_APP,
                browser.send(Map.of("otp", OneTimeCode.of(secondFactor, 1))));
    }

    private Page enterThePassword() throws IOException, InterruptedException {
        return browser.send(
                Map.of("username", Stack.ofLogin("Name"), "password", Stack.ofLogin("Password")));
    }

    private void makeAVaultWithACode() throws IOException, InterruptedException {
        assertEquals(201, post("/api/vault", "{}"), browser::text);
        assertEquals(201, post("/api/vault/methods", "{\"kind\":" + KIND + "}"), browser::text);
        String method = found(ID);
        for (String purpose : new String[] {"ENROL_METHOD", "TEST_METHOD"}) {
            useTheKey(
                    "{\"purpose\":\"%s\",\"methodKind\":%s,\"methodId\":\"%s\"}"
                            .formatted(purpose, KIND, method));
        }
    }

    private void useTheKey(String check) throws IOException, InterruptedException {
        assertEquals(201, post("/api/vault/checks", check), browser::text);
        String path = "/api/vault/checks/" + found(ID) + "/unlock-key";
        BodyPublisher key = BodyPublishers.ofString(KEY.text(), US_ASCII);
        assertEquals(
                200,
                browser.sendToTheApp("PUT", path, key, "Content-Type", "application/octet-stream"),
                browser::text);
    }

    private int post(String path, String json) throws IOException, InterruptedException {
        return browser.sendToTheApp(
                "POST",
                path,
                BodyPublishers.ofString(json),
                "Content-Type",
                "application/json",
                "Idempotency-Key",
                UUID.randomUUID().toString());
    }

    private String vaultCookie() {
        String value = browser.cookiesOfTheApp().get(VAULT_COOKIE);
        assertTrue(value != null, "the browser has a vault cookie");
        return value;
    }

    private String appState() throws IOException, InterruptedException {
        browser.openApp("/api/me");
        return found(APP_STATE);
    }

    private String found(Pattern pattern) {
        Matcher matcher = pattern.matcher(browser.text());
        assertTrue(matcher.find(), () -> "the answer does not have " + pattern);
        return matcher.group(1);
    }
}
