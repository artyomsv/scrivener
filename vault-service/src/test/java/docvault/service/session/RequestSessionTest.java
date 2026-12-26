package docvault.service.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.SessionRows;
import docvault.service.ops.InstanceLockLost;
import docvault.service.ops.TestCertificate;
import docvault.service.vault.dao.TestVaults;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-SES-02: only an action of the user moves the idle end. Also which requests come to a path that
 * needs an open vault (docs/spec/01, section 10.4), with a real login and database.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("FR-06")
class RequestSessionTest {

    static final String OPEN = "/api/test-needs/parts/open";

    private static final String ACTIVITY = "X-Docvault-Activity";
    private static final Duration FRESH = Duration.ofMinutes(1);

    private static TestVaults users;

    @Inject OpenVaults vaults;
    @Inject SessionProbe probe;

    private String user;
    private SessionCall browser;

    @BeforeAll
    static void connect() {
        users = new TestVaults();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @BeforeEach
    void logIn() throws Exception {
        user = users.add();
        activate(users, user);
        browser = SessionCall.of(user, FRESH);
    }

    @AfterEach
    void closeTheVaults() {
        vaults.instanceLockLost(new InstanceLockLost());
    }

    /** Ends the set-up. The two locked values open nothing. */
    static void activate(TestVaults users, String user) {
        users.asUser(
                user,
                tx ->
                        tx.update(
                                """
                                UPDATE vault.vault
                                   SET state = 'ACTIVE', method_list_check = sha256('TEST'),
                                       locked_content = '\\x01'
                                """,
                                Binder.NONE));
    }

    static void assertRefused(int status, String code, HttpResponse<String> answer) {
        assertEquals(status, answer.statusCode(), answer::body);
        assertEquals(code, new JsonObject(answer.body()).getString("code"));
    }

    @Test
    void onlyTheCookieOfASessionOpensThePath() throws Exception {
        assertRefused(423, "vault_locked", browser.get(OPEN));
        String value = browser.startAndKeep();
        SessionCall.okay(browser.get(OPEN));

        String unknown = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]);
        for (String wrong : List.of(unknown, value.substring(1), value + "A", "", "TEST")) {
            browser.keep(wrong);
            assertRefused(423, "vault_locked", browser.get(OPEN));
        }

        browser.keep(value);
        SessionCall.okay(browser.get(OPEN));
        assertEquals(List.of("VAULT_UNLOCKED - " + onlyRow().id()), SessionLog.of(users, user));
    }

    /** The filter asks for the session before anybody looks at the ID in the path. */
    @Test
    void aLockedVaultAnswersTheSameForARealAndARandomId() throws Exception {
        String real = SessionProbe.PATH + "/" + users.load(user).id().value();
        String random = SessionProbe.PATH + "/" + UUID.randomUUID();
        int before = probe.reads.get();

        HttpResponse<String> answer = browser.get(real);
        assertRefused(423, "vault_locked", answer);
        assertEquals(withoutRequestId(answer), withoutRequestId(browser.get(random)));
        assertEquals(before, probe.reads.get(), "no resource saw an ID");

        browser.startAndKeep();
        assertEquals("TEST-found", SessionCall.okay(browser.get(real)));
        assertRefused(404, "not_found", browser.get(random));
        assertEquals(before + 2, probe.reads.get());
    }

    @Test
    void pollingDoesNotMoveTheIdleEnd() throws Exception {
        browser.startAndKeep();
        SessionRows.set(user, "idle_ends_at = now() + interval '1 minute'");
        SessionRow before = onlyRow();

        SessionCall.okay(browser.get(OPEN));
        SessionCall.okay(browser.get(OPEN, ACTIVITY, "1"));
        SessionCall.okay(browser.get(OPEN, ACTIVITY, "user", ACTIVITY, "user"));
        SessionCall.okay(browser.get("/api/me", ACTIVITY, "user"));

        assertEquals(before.idleEndsAt(), onlyRow().idleEndsAt());
    }

    @Test
    void anActionOfTheUserMovesOnlyTheIdleEnd() throws Exception {
        browser.startAndKeep();
        SessionRows.set(user, "idle_ends_at = now() + interval '1 minute'");
        SessionRow before = onlyRow();

        SessionCall.okay(browser.get(OPEN, ACTIVITY, "user"));

        SessionRow after = onlyRow();
        assertTrue(after.idleEndsAt().isAfter(before.idleEndsAt().plus(Duration.ofMinutes(13))));
        assertEquals(before.totalEndsAt(), after.totalEndsAt());

        SessionCall.okay(browser.get(OPEN, ACTIVITY, "user"));
        assertEquals(after.idleEndsAt(), onlyRow().idleEndsAt(), "a gain below 15 seconds");
    }

    /** An action comes too late then. The row waits for the sweep, and it is no alarm. */
    @ParameterizedTest
    @ValueSource(strings = {"idle_ends_at = now()", "idle_ends_at = now(), total_ends_at = now()"})
    void anEndedSessionIsLocked(String end) throws Exception {
        browser.startAndKeep();
        SessionRows.set(user, end);
        SessionRow ended = onlyRow();

        assertRefused(423, "vault_locked", browser.get(OPEN, ACTIVITY, "user"));

        assertLocked(browser.me());
        assertEquals(ended.idleEndsAt(), onlyRow().idleEndsAt());
        assertEquals(1, SessionLog.of(users, user).size());
    }

    @Test
    void theAnswerOfMeHasTheTwoEnds() throws Exception {
        assertLocked(browser.me());
        browser.startAndKeep();

        assertOpen("OPEN", browser.me());
        assertLocked(SessionCall.of(user, FRESH).me());
    }

    /** During the first run the session is there, but nothing except the vault itself works. */
    @Test
    void theSetupMustEndBeforeOtherPathsWork() throws Exception {
        user = users.add();
        browser = SessionCall.of(user, FRESH);
        assertRefused(423, "vault_locked", browser.get(OPEN));
        browser.startAndKeep();
        SessionRows.set(user, "idle_ends_at = now() + interval '1 minute'");
        SessionRow before = onlyRow();

        assertRefused(409, "vault_setup_incomplete", browser.get(OPEN, ACTIVITY, "user"));

        assertEquals(before.idleEndsAt(), onlyRow().idleEndsAt());
        assertOpen("SETUP", browser.me());
    }

    /** The key is not there. The row stays, because the vault can open again with it. */
    @Test
    void aSessionWithoutItsVaultInMemoryIsLocked() throws Exception {
        browser.startAndKeep();
        vaults.instanceLockLost(new InstanceLockLost());

        assertRefused(423, "vault_locked", browser.get(OPEN));
        assertLocked(browser.me());
        onlyRow();
    }

    @Test
    void aSessionWithAnOldEpochIsLocked() throws Exception {
        browser.startAndKeep();
        users.asUser(user, TestVaults::raiseEpoch);

        assertRefused(423, "vault_locked", browser.get(OPEN));
        assertLocked(browser.me());
    }

    private void assertOpen(String state, JsonObject me) {
        SessionRow row = onlyRow();
        assertEquals(state, me.getString("appState"));
        assertEquals(row.idleEndsAt(), Instant.parse(me.getString("idleEndsAt")));
        assertEquals(row.totalEndsAt(), Instant.parse(me.getString("totalEndsAt")));
    }

    static void assertLocked(JsonObject me) {
        assertEquals("LOCKED", me.getString("appState"));
        assertFalse(me.containsKey("idleEndsAt"));
        assertFalse(me.containsKey("totalEndsAt"));
    }

    private SessionRow onlyRow() {
        List<SessionRow> rows = SessionRow.of(users, user);
        assertEquals(1, rows.size());
        return rows.getFirst();
    }

    private static String withoutRequestId(HttpResponse<String> answer) {
        Map<String, List<String>> headers = new TreeMap<>(answer.headers().map());
        String id = headers.remove("x-request-id").getFirst();
        return answer.statusCode() + " " + headers + " " + answer.body().replace(id, "");
    }
}
