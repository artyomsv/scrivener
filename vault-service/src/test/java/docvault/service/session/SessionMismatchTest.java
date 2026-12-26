package docvault.service.session;

import static docvault.service.session.RequestSessionTest.OPEN;
import static docvault.service.session.RequestSessionTest.activate;
import static docvault.service.session.RequestSessionTest.assertLocked;
import static docvault.service.session.RequestSessionTest.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.db.SessionRows;
import docvault.service.log.LogLines;
import docvault.service.ops.InstanceLockLost;
import docvault.service.ops.TestCertificate;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.TestVaults;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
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

/**
 * T-SES-05: the vault cookie of A with the login of B, and with another login of A. The part of the
 * logout comes with the end of the sessions (docs/spec/01, section 10.5).
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("NFR-17")
class SessionMismatchTest {

    private static final Duration FRESH = Duration.ofMinutes(1);

    private static final Set<String> FIELDS_OF_AN_ALARM =
            Set.of("ts", "level", "service", "version", "event", "failureCode");

    private static TestVaults users;

    @Inject OpenVaults vaults;

    private String a;
    private SessionCall browserOfA;
    private String cookieOfA;
    private SessionRow sessionOfA;

    @BeforeAll
    static void connect() {
        users = new TestVaults();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @BeforeEach
    void openTheVaultOfA() throws Exception {
        a = users.add();
        activate(users, a);
        browserOfA = SessionCall.of(a, FRESH);
        cookieOfA = browserOfA.startAndKeep();
        sessionOfA = SessionRow.of(users, a).getFirst();
        SessionCall.okay(browserOfA.get(OPEN));
    }

    @AfterEach
    void closeTheVaults() {
        vaults.instanceLockLost(new InstanceLockLost());
    }

    @Test
    void theLoginOfAnotherUserEndsTheSession() throws Exception {
        String b = users.add();
        activate(users, b);
        SessionCall browserOfB = SessionCall.of(b, FRESH);
        browserOfB.keep(cookieOfA);
        List<String> logOfA = SessionLog.of(users, a);

        assertOneAlarm(b, () -> browserOfB.get(OPEN));

        assertEquals(List.of(), SessionRow.of(users, a));
        assertFalse(isInMemory(), "the key of A is still there");
        assertEquals(List.of("SECURITY_ALARM -"), SessionLog.of(users, b));
        assertEquals(logOfA, SessionLog.of(users, a), "B writes nothing into the log of A");
        assertRefused(423, "vault_locked", browserOfA.get(OPEN));

        assertRefused(423, "vault_locked", browserOfB.get(OPEN));
        assertEquals(1, SessionLog.of(users, b).size(), "the cookie is of nobody now");
    }

    /** The other session of A stays, and so does the vault in memory. */
    @Test
    void anotherLoginOfTheSameUserEndsTheSession() throws Exception {
        SessionCall phoneOfA = SessionCall.of(a, FRESH);
        phoneOfA.startAndKeep();
        SessionCall newLogin = SessionCall.of(a, FRESH);
        newLogin.keep(cookieOfA);
        int before = SessionLog.of(users, a).size();

        assertOneAlarm(a, () -> newLogin.get(OPEN));

        List<String> log = SessionLog.of(users, a);
        assertEquals(
                List.of(
                        "VAULT_LOCKED LOGIN_CHANGED " + sessionOfA.id(),
                        "SECURITY_ALARM - " + sessionOfA.id()),
                log.subList(before, log.size()));
        assertRefused(423, "vault_locked", browserOfA.get(OPEN));
        SessionCall.okay(phoneOfA.get(OPEN));
        assertTrue(isInMemory());
    }

    /** The first request of a new person can come before GET /api/me makes the user row. */
    @Test
    void aLoginWithoutAUserRowEndsTheSessionToo() throws Exception {
        String unknown = "TEST-" + UUID.randomUUID();
        SessionCall browser = SessionCall.of(unknown, FRESH);
        browser.keep(cookieOfA);

        assertOneAlarm(unknown, () -> browser.get(OPEN));

        assertEquals(List.of(), SessionRow.of(users, a));
    }

    /** After the end of a session, a new login in the same browser is the normal way. */
    @Test
    void anEndedSessionIsNoAlarm() throws Exception {
        SessionRows.set(a, "idle_ends_at = now()");
        String b = users.add();

        for (String user : List.of(a, b)) {
            SessionCall browser = SessionCall.of(user, FRESH);
            browser.keep(cookieOfA);
            assertRefused(423, "vault_locked", browser.get(OPEN));
        }

        assertEquals(1, SessionRow.of(users, a).size());
        assertEquals(1, SessionLog.of(users, a).size());
        assertEquals(List.of(), SessionLog.of(users, b));
    }

    /** The page repeats this request, and it changes nothing. */
    @Test
    void meOnlySaysThatTheVaultIsLocked() throws Exception {
        SessionCall newLogin = SessionCall.of(a, FRESH);
        newLogin.keep(cookieOfA);

        assertLocked(newLogin.me());

        assertEquals(1, SessionRow.of(users, a).size());
        SessionCall.okay(browserOfA.get(OPEN));
    }

    private boolean isInMemory() {
        return vaults.openNow().contains(new VaultId(sessionOfA.vault()));
    }

    /** The log says the kind, and not whose session or whose login it was. */
    private void assertOneAlarm(String sender, Callable<HttpResponse<String>> request) {
        List<HttpResponse<String>> answers = new ArrayList<>();
        List<JsonObject> lines = LogLines.ofRequests(() -> answers.add(call(request)));

        assertRefused(423, "vault_locked", answers.getFirst());
        List<JsonObject> alarms =
                lines.stream()
                        .filter(line -> "security_alarm".equals(line.getString("event")))
                        .toList();
        assertEquals(1, alarms.size());
        assertEquals("session_mismatch", alarms.getFirst().getString("failureCode"));
        assertEquals(FIELDS_OF_AN_ALARM, alarms.getFirst().fieldNames());
        String all = lines + answers.getFirst().body();
        for (String secret :
                List.of(
                        cookieOfA,
                        HexFormat.of().formatHex(sessionOfA.lookupId()),
                        sessionOfA.sid(),
                        sessionOfA.id().toString(),
                        sessionOfA.vault().toString(),
                        a,
                        sender)) {
            // Everybody can read the report of a test, so it does not show the value.
            assertFalse(all.contains(secret), "a secret or an ID is in the log or in the answer");
        }
    }

    private static HttpResponse<String> call(Callable<HttpResponse<String>> request) {
        try {
            return request.call();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
