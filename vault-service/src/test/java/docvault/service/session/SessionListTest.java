package docvault.service.session;

import static docvault.service.session.RequestSessionTest.OPEN;
import static docvault.service.session.RequestSessionTest.activate;
import static docvault.service.session.RequestSessionTest.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.db.SessionRows;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.TestVaults;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-SES-09: the list of the vault sessions with start time and device type, and the end of one of
 * them (docs/spec/01, section 10.5). With a real login and database.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-06", "FR-15", "NFR-02"})
class SessionListTest {

    private static final String LIST = "/api/vault/sessions";
    private static final Duration FRESH = Duration.ofMinutes(1);

    private static final Set<String> FIELDS =
            Set.of(
                    "id",
                    "current",
                    "deviceType",
                    "startedAt",
                    "lastActiveAt",
                    "idleEndsAt",
                    "totalEndsAt");

    private static TestVaults users;

    @Inject OpenVaults vaults;

    private String a;
    private SessionCall desktop;
    private SessionCall phone;
    private SessionRow ofDesktop;
    private SessionRow ofPhone;
    private final List<String> cookies = new ArrayList<>();

    @BeforeAll
    static void connect() {
        users = new TestVaults();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @BeforeEach
    void openTheVaultInTwoBrowsers() throws Exception {
        a = users.add();
        activate(users, a);
        desktop = SessionCall.of(a, FRESH);
        start(desktop, "CANARY-agent (Windows NT 0.0)");
        ofDesktop = SessionRow.of(users, a).getFirst();
        phone = SessionCall.of(a, FRESH);
        start(phone, SessionCall.AGENT);
        ofPhone = SessionRow.of(users, a).getLast();
    }

    private void start(SessionCall browser, String agent) throws Exception {
        String cookie = SessionCall.valueOf(SessionCall.started(browser.startAs(agent)));
        browser.keep(cookie);
        cookies.add(cookie);
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @Test
    void theListHasEachSessionAndMarksTheOneOfThisBrowser() throws Exception {
        List<JsonObject> seen = list(desktop);

        assertEquals(2, seen.size());
        assertSession(ofPhone, "PHONE", false, seen.getFirst());
        assertSession(ofDesktop, "DESKTOP", true, seen.getLast());
        assertSession(ofPhone, "PHONE", true, list(phone).getFirst());
    }

    private static void assertSession(
            SessionRow row, String device, boolean isCurrent, JsonObject seen) {
        assertEquals(FIELDS, seen.fieldNames());
        assertEquals(row.id().toString(), seen.getString("id"));
        assertEquals(device, seen.getString("deviceType"));
        assertEquals(isCurrent, seen.getBoolean("current"));
        assertEquals(row.createdAt(), time(seen, "startedAt"));
        assertEquals(row.createdAt(), time(seen, "lastActiveAt"));
        assertEquals(row.idleEndsAt(), time(seen, "idleEndsAt"));
        assertEquals(row.totalEndsAt(), time(seen, "totalEndsAt"));
    }

    @Test
    void anotherSessionEndsAndThisOneGoesOn() throws Exception {
        HttpResponse<String> answer = desktop.end(ofPhone.id());

        assertEquals(204, answer.statusCode(), answer::body);
        assertEquals(List.of(), SessionCall.vaultCookies(answer));
        assertRefused(423, "vault_locked", phone.get(OPEN));
        SessionCall.okay(desktop.get(OPEN));
        assertTrue(isInMemory());
        assertEquals(List.of(ofDesktop.id().toString()), ids(desktop));
        assertEquals("VAULT_LOCKED USER_ENDED_SESSION " + ofPhone.id(), lastLine());
    }

    /** The key goes with the last session, and the cookie goes with its own one. */
    @Test
    void theEndOfTheOwnSessionDeletesItsCookieAndTheKey() throws Exception {
        assertEquals(204, phone.end(ofPhone.id()).statusCode());
        assertTrue(isInMemory(), "the session on the desktop needs the key");

        HttpResponse<String> answer = desktop.end(ofDesktop.id());

        assertEquals(204, answer.statusCode(), answer::body);
        assertCookieIsDeleted(answer);
        assertFalse(isInMemory());
        assertRefused(423, "vault_locked", desktop.get(OPEN));
        assertEquals(List.of(), ids(desktop));
        assertEquals("VAULT_LOCKED USER_ENDED_SESSION " + ofDesktop.id(), lastLine());
    }

    /** B also sends the cookie of A. The answer is that for an ID that nobody has. */
    @Test
    void anotherUserSeesAndEndsNoSessionOfA() throws Exception {
        String b = users.add();
        SessionCall browserOfB = SessionCall.of(b, FRESH);
        browserOfB.keep(cookies.getFirst());
        List<String> log = SessionLog.of(users, a);

        assertEquals(List.of(), list(browserOfB));
        for (UUID id : List.of(ofDesktop.id(), UUID.randomUUID())) {
            HttpResponse<String> answer = browserOfB.end(id);
            assertRefused(404, "not_found", answer);
            assertEquals(List.of(), SessionCall.vaultCookies(answer));
        }

        assertEquals(2, SessionRow.of(users, a).size());
        assertEquals(log, SessionLog.of(users, a));
        assertEquals(List.of(), SessionLog.of(users, b));
        SessionCall.okay(desktop.get(OPEN));
    }

    /** The person has only a login here, for example because the other device is lost. */
    @Test
    void aBrowserWithALockedVaultCanDoBoth() throws Exception {
        SessionCall locked = SessionCall.of(a, FRESH);

        assertEquals(2, list(locked).size());
        assertTrue(list(locked).stream().noneMatch(one -> one.getBoolean("current")));
        assertEquals(204, locked.end(ofPhone.id()).statusCode());
        assertRefused(404, "not_found", locked.end(ofPhone.id()));
        assertEquals(List.of(ofDesktop.id().toString()), ids(locked));
    }

    /** The row waits for the sweep. It is not in the list, and its end keeps the true reason. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "idle_ends_at = now() | IDLE",
                "idle_ends_at = now(), total_ends_at = now() | TOTAL"
            })
    void aSessionThatIsOverIsNotInTheList(String end, String reason) throws Exception {
        SessionRows.set(a, end);

        assertEquals(List.of(), list(desktop));

        assertEquals(204, desktop.end(ofPhone.id()).statusCode());
        assertEquals("VAULT_LOCKED " + reason + " " + ofPhone.id(), lastLine());
    }

    /** The list only reads, so a cookie of an older login ends nothing. */
    @Test
    void aCookieOfAnotherLoginIsNotTheSessionOfThisBrowser() throws Exception {
        SessionCall newLogin = SessionCall.of(a, FRESH);
        newLogin.keep(cookies.getFirst());
        List<String> log = SessionLog.of(users, a);

        assertTrue(list(newLogin).stream().noneMatch(one -> one.getBoolean("current")));

        assertEquals(log, SessionLog.of(users, a));
        SessionCall.okay(desktop.get(OPEN));
        assertCookieIsDeleted(newLogin.end(ofDesktop.id()));
    }

    @Test
    void noAnswerAndNoLogHasASecretOfASession() {
        List<HttpResponse<String>> answers = new ArrayList<>();
        List<JsonObject> lines =
                LogLines.ofRequests(() -> {
                    answers.add(done(() -> desktop.get(LIST)));
                    answers.add(done(() -> desktop.stayOpen()));
                    answers.add(done(() -> desktop.end(UUID.randomUUID())));
                    answers.add(done(() -> desktop.end(ofPhone.id())));
                    answers.add(done(() -> desktop.end(ofDesktop.id())));
                });

        assertEquals(
                List.of(200, 200, 404, 204, 204),
                answers.stream().map(HttpResponse::statusCode).toList());
        StringBuilder all = new StringBuilder(lines.toString());
        answers.forEach(answer -> all.append(answer.headers().map()).append(answer.body()));
        for (String secret : secrets()) {
            // Everybody can read the report of a test, so it does not show the value.
            assertFalse(all.indexOf(secret) >= 0, "a secret is in the log or in an answer");
        }
    }

    private List<String> secrets() {
        List<String> secrets = new ArrayList<>(cookies);
        secrets.addAll(List.of("CANARY-", "Windows NT", a));
        for (SessionRow row : List.of(ofDesktop, ofPhone)) {
            secrets.add(row.sid());
            for (byte[] bytes : List.of(row.lookupId(), row.lockedKey())) {
                secrets.add(HexFormat.of().formatHex(bytes));
                secrets.add(Base64.getEncoder().encodeToString(bytes));
                secrets.add(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
            }
        }
        return secrets;
    }

    private static <T> T done(Callable<T> request) {
        try {
            return request.call();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void assertCookieIsDeleted(HttpResponse<String> answer) {
        List<String> sent = SessionCall.vaultCookies(answer);
        assertEquals(1, sent.size());
        assertTrue(sent.getFirst().startsWith("__Host-docvault=;"), "the cookie has no value");
        assertTrue(sent.getFirst().contains("Max-Age=0;"), "the browser deletes it");
    }

    private static List<JsonObject> list(SessionCall browser) throws Exception {
        return new JsonObject(SessionCall.okay(browser.get(LIST)))
                .getJsonArray("items").stream().map(JsonObject.class::cast).toList();
    }

    private static List<String> ids(SessionCall browser) throws Exception {
        return list(browser).stream().map(one -> one.getString("id")).toList();
    }

    private static Instant time(JsonObject seen, String field) {
        return Instant.parse(seen.getString(field));
    }

    private String lastLine() {
        return SessionLog.of(users, a).getLast();
    }

    private boolean isInMemory() {
        return vaults.openNow().contains(new VaultId(ofDesktop.vault()));
    }
}
