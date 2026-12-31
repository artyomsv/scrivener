package docvault.stack;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.stack.Browser.Page;
import java.io.IOException;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The person of create-user.sh, who makes a vault, locks it, opens it again, sends some files and
 * logs out. The unlock keys, the old vault cookies and the files are markers, so a search can look
 * for them.
 */
final class Person {

    private static final String CODE = "VAULT_CODE";

    /** For each kind of method a key of 32 bytes. */
    private static final Map<String, Marker> KEYS =
            Map.of(CODE, Marker.fresh("code-key"), "RECOVERY_KEY", Marker.fresh("paperkey"));

    private static final String UNLOCK = "{\"purpose\":\"UNLOCK\",\"methodKind\":\"" + CODE + "\"}";

    /** A restart, or the time until the service has its database again. */
    private static final Duration LONGEST_BREAK = Duration.ofSeconds(90);

    /** All that belongs to the vaults, as the database holds it. */
    private static final String VAULTS =
            """
            SELECT string_agg(v::text || m::text, ' ' ORDER BY m.id)
              FROM vault.vault v JOIN vault.unlock_method m ON m.vault_id = v.id
            """;

    private static final String VAULT_COOKIE = "__Host-docvault";

    private static final Pattern ID = Pattern.compile("\"id\":\"([^\"]+)\"");

    private static final Pattern APP_STATE = Pattern.compile("\"appState\":\"(\\w+)\"");

    private final Browser browser;

    private final Containers stack;

    /** The container of the database. */
    private final String postgres;

    private final LiveSearch live;

    private final List<Marker> oldCookies = new ArrayList<>();

    /** The files that stopped in the middle. */
    private HalfFiles halves;

    private Person(Browser browser, Containers stack, LiveSearch live) {
        this.browser = browser;
        this.stack = stack;
        this.postgres = stack.postgres();
        this.live = live;
    }

    /**
     * Gives the two keys that it has sent, then the cookies of its vault sessions, and the marks of
     * its files.
     *
     * @param live looks into the containers while a file is on its way
     */
    static List<Marker> useAVault(Containers stack, LiveSearch live) throws Exception {
        KEYS.values().forEach(key -> assertEquals(32, key.text().getBytes(US_ASCII).length));
        List<Marker> sent = new ArrayList<>(KEYS.values());
        try (Browser browser = new Browser()) {
            Person person = new Person(browser, stack, live);
            person.useIt();
            person.goOnAfterARestartAndACrash();
            sent.addAll(person.oldCookies);
            sent.addAll(SentFiles.MARKERS);
        }
        return sent;
    }

    private void useIt() throws Exception {
        String secondFactor = firstLogin();
        makeAVault();
        assertEquals("OPEN", appState());

        String oldCookie = vaultCookie();
        assertEquals(204, post("/api/vault/lock", "{\"scope\":\"THIS\"}"));
        browser.keepForTheApp(VAULT_COOKIE, oldCookie);
        assertEquals("LOCKED", appState(), "the old cookie opens nothing");

        useTheKey(CODE, UNLOCK);
        assertEquals("OPEN", appState());
        halves = SentFiles.send(browser, stack, live);

        oldCookie = vaultCookie();
        String session =
                Docker.ask(
                        postgres,
                        "SELECT id FROM session.vault_session ORDER BY created_at DESC LIMIT 1");
        assertEquals(1, rowsOf(session), "the vault session has a row");
        assertEquals(Page.START_OF_THE_APP, browser.openApp("/api/auth/logout"));
        assertEquals("ANONYMOUS", appState());
        // The next login has another "sid", so its state alone would say nothing about this end.
        assertEquals(0, rowsOf(session), "the logout ends the vault session");
        nextLogin(secondFactor);
        browser.keepForTheApp(VAULT_COOKIE, oldCookie);
        assertEquals("LOCKED", appState(), "the vault does not open with the next login");
    }

    /**
     * T-SES-04. The cookie opens the vault again after a restart of the service. A crash of the
     * database deletes the sessions and nothing else, so the person unlocks again. The start also
     * begins the work of a day, and it deletes the files that stopped in the middle.
     */
    private void goOnAfterARestartAndACrash() throws IOException, InterruptedException {
        useTheKey(CODE, UNLOCK);
        vaultCookie();
        Docker.run("restart", stack.service());
        waitFor("OPEN");
        // Before the crash: a round of the deletion that meets it waits for an hour.
        halves.assertNothingIsLeft();
        assertEquals(200, stayOpen(), browser::text);

        String before = Docker.ask(postgres, VAULTS);
        Docker.crash(postgres);
        waitFor("LOCKED");
        assertTrue(before.equals(Docker.ask(postgres, VAULTS)), "the vault is as before");
        unlockWhenReady();
        assertEquals(200, stayOpen(), browser::text);
        vaultCookie();
    }

    /** It needs the open vault, so it opens a vault that is only in the database. */
    private int stayOpen() throws IOException, InterruptedException {
        return post("/api/vault/activity", "{}");
    }

    private void waitFor(String state) throws IOException, InterruptedException {
        Instant end = Instant.now().plus(LONGEST_BREAK);
        browser.openApp("/api/me");
        while (!browser.text().contains("\"appState\":\"" + state + "\"")) {
            assertTrue(Instant.now().isBefore(end), browser::text);
            Thread.sleep(500);
            browser.openApp("/api/me");
        }
    }

    /** The service opens no vault before it has the lock of the only instance again. */
    private void unlockWhenReady() throws IOException, InterruptedException {
        Instant end = Instant.now().plus(LONGEST_BREAK);
        while (post("/api/vault/checks", UNLOCK) != 201 || sendTheKey(CODE) != 200) {
            assertTrue(Instant.now().isBefore(end), browser::text);
            Thread.sleep(1000);
        }
    }

    private int rowsOf(String session) throws IOException {
        return Integer.parseInt(
                Docker.ask(
                        postgres,
                        "SELECT count(*) FROM session.vault_session WHERE id = '"
                                + UUID.fromString(session)
                                + "'"));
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
        assertEquals(200, sendTheKey(kind), browser::text);
    }

    /** For the check of the last answer. */
    private int sendTheKey(String kind) throws IOException, InterruptedException {
        String path = "/api/vault/checks/" + found(ID) + "/unlock-key";
        BodyPublisher key = BodyPublishers.ofString(KEYS.get(kind).text(), US_ASCII);
        return browser.sendToTheApp("PUT", path, key, "Content-Type", "application/octet-stream");
    }

    private int post(String path, String json) throws IOException, InterruptedException {
        return browser.postToTheApp(path, json);
    }

    private String vaultCookie() {
        String value = browser.cookiesOfTheApp().get(VAULT_COOKIE);
        assertTrue(value != null, "the browser has a vault cookie");
        oldCookies.add(new Marker("cookie-" + (oldCookies.size() + 1), value));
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
