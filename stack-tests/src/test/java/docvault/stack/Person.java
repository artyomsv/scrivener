package docvault.stack;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.stack.Browser.Page;
import java.io.IOException;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The person of create-user.sh, who makes a vault, locks it, opens it again and logs out. The
 * unlock keys are markers, so a search can look for them.
 */
final class Person {

    private static final String CODE = "VAULT_CODE";

    /** For each kind of method a key of 32 bytes. */
    private static final Map<String, Marker> KEYS =
            Map.of(CODE, Marker.fresh("code-key"), "RECOVERY_KEY", Marker.fresh("paperkey"));

    private static final String VAULT_COOKIE = "__Host-docvault";

    private static final Pattern ID = Pattern.compile("\"id\":\"([^\"]+)\"");

    private static final Pattern APP_STATE = Pattern.compile("\"appState\":\"(\\w+)\"");

    private final Browser browser;

    private Person(Browser browser) {
        this.browser = browser;
    }

    /** Gives the keys that it has sent. */
    static List<Marker> useAVault()
            throws IOException, InterruptedException, GeneralSecurityException {
        KEYS.values().forEach(key -> assertEquals(32, key.text().getBytes(US_ASCII).length));
        try (Browser browser = new Browser()) {
            new Person(browser).useIt();
        }
        return List.copyOf(KEYS.values());
    }

    private void useIt() throws IOException, InterruptedException, GeneralSecurityException {
        String secondFactor = firstLogin();
        makeAVault();
        assertEquals("OPEN", appState());

        String oldCookie = vaultCookie();
        assertEquals(204, post("/api/vault/lock", "{\"scope\":\"THIS\"}"));
        browser.keepForTheApp(VAULT_COOKIE, oldCookie);
        assertEquals("LOCKED", appState(), "the old cookie opens nothing");

        useTheKey(CODE, "{\"purpose\":\"UNLOCK\",\"methodKind\":\"" + CODE + "\"}");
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

    /** The vault code comes first, because its first use opens the vault. */
    private void makeAVault() throws IOException, InterruptedException {
        assertEquals(201, post("/api/vault", "{}"), browser::text);
        for (String kind : List.of(CODE, "RECOVERY_KEY")) {
            assertEquals(
                    201, post("/api/vault/methods", "{\"kind\":\"" + kind + "\"}"), browser::text);
            String method = found(ID);
            for (String purpose : List.of("ENROL_METHOD", "TEST_METHOD")) {
                useTheKey(
                        kind,
                        "{\"purpose\":\"%s\",\"methodKind\":\"%s\",\"methodId\":\"%s\"}"
                                .formatted(purpose, kind, method));
            }
        }
    }

    private void useTheKey(String kind, String check) throws IOException, InterruptedException {
        assertEquals(201, post("/api/vault/checks", check), browser::text);
        String path = "/api/vault/checks/" + found(ID) + "/unlock-key";
        BodyPublisher key = BodyPublishers.ofString(KEYS.get(kind).text(), US_ASCII);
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
