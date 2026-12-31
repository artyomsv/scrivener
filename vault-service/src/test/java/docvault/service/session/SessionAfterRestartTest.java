package docvault.service.session;

import static docvault.service.session.DamagedAfterRestartTest.done;
import static docvault.service.session.RequestSessionTest.OPEN;
import static docvault.service.session.RequestSessionTest.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.RowLocks;
import docvault.service.db.SessionRows;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.vault.TestUnlock;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.TestVaults;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-SES-04 with an empty memory, as after a restart: the session rows are still there, and the
 * cookie opens the vault again (docs/spec/01, section 11.3). The real restart and the crash of the
 * database are in the module stack-tests, and a damaged vault is in DamagedAfterRestartTest.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-06", "NFR-02"})
class SessionAfterRestartTest {

    private static final int PLACES = 8;

    private static TestUsers users;
    private static TestVaults rows;

    @Inject OpenVaults vaults;
    @Inject SessionProbe probe;

    private final AtomicInteger opened = new AtomicInteger();

    private String user;
    private TestBrowser browser;
    private SessionRow session;

    @BeforeAll
    static void connect() {
        users = new TestUsers();
        rows = new TestVaults();
    }

    @AfterAll
    static void close() {
        rows.close();
        users.close();
    }

    @BeforeEach
    void emptyTheMemory() throws Exception {
        user = users.add();
        browser = TestUnlock.openNew(users, user);
        session = sessions().getFirst();
        TestPlaces.free(vaults);
        probe.onOpened = opened::incrementAndGet;
    }

    @AfterEach
    void closeTheVaults() {
        probe.onOpened = () -> {};
        TestPlaces.free(vaults);
    }

    @Test
    void theNextRequestOpensTheVaultWithoutAnUnlock() throws Exception {
        assertEquals("OPEN", browser.me().getString("appState"));
        assertFalse(isInMemory(), "GET /api/me only reads");

        assertEquals(200, browser.get(OPEN).statusCode());

        assertTrue(isInMemory());
        assertEquals(200, browser.get(OPEN).statusCode());
        assertEquals(1, opened.get());
        SessionRow after = sessions().getFirst();
        assertEquals(session.id(), after.id());
        assertEquals(session.idleEndsAt(), after.idleEndsAt());
        assertEquals(session.totalEndsAt(), after.totalEndsAt());
        assertEquals(List.of("VAULT_UNLOCKED - " + session.id()), SessionLog.of(rows, user));
    }

    /** GET /api/vault needs no open vault, but it shows more when there is one. */
    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "SETUP"})
    void aPathThatOnlyLooksForAnOpenVaultOpensItToo(String state) throws Exception {
        if (state.equals("SETUP")) {
            change("UPDATE vault.vault SET state = 'SETUP', locked_content = NULL");
        }

        assertEquals(200, browser.get("/api/vault").statusCode());

        assertTrue(isInMemory());
        assertEquals(1, sessions().size());
    }

    @Test
    void anActionMovesTheIdleEndAndNeverTheTotalEnd() throws Exception {
        SessionRows.set(user, "idle_ends_at = now() + interval '1 minute'");
        SessionRow before = sessions().getFirst();

        assertEquals(200, browser.get(OPEN, "X-Docvault-Activity", "user").statusCode());

        SessionRow after = sessions().getFirst();
        assertTrue(after.idleEndsAt().isAfter(before.idleEndsAt().plus(Duration.ofMinutes(13))));
        assertEquals(session.totalEndsAt(), after.totalEndsAt());
    }

    /** One user has one vault, so the last change needs the vault of another user. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "locked_vault_key = set_byte(locked_vault_key, 20,"
                        + " get_byte(locked_vault_key, 20) # 1)",
                "total_ends_at = total_ends_at + interval '1 second'",
                "id = gen_random_uuid()",
                "vault_id = (SELECT v.id FROM vault.vault v WHERE v.owner_sub <> sub LIMIT 1)"
            })
    void aChangedSessionOpensNothing(String change) throws Exception {
        rows.add();
        SessionRows.set(user, change);
        session = sessions().getFirst();

        assertOnlyLocked("session_row_damaged");
        assertEnded("SECURITY_ALARM - " + session.id());
    }

    /** An old row of the vault is back. The database refuses this epoch in a new session row. */
    @Test
    void aSessionWithANewerEpochThanItsVaultOpensNothing() throws Exception {
        rows.asUser(user, TestVaults::raiseEpoch);
        SessionRows.set(user, "epoch = epoch + 1");
        change("UPDATE vault.vault SET epoch = epoch - 1");

        assertOnlyLocked("session_row_damaged");
        assertEnded("SECURITY_ALARM - " + session.id());
    }

    @Test
    void aSessionWithTheKeyOfAnOldEpochIsDeleted() throws Exception {
        rows.asUser(user, TestVaults::raiseEpoch);

        assertEquals("LOCKED", browser.me().getString("appState"));
        assertOnlyLocked();
        assertEnded();
    }

    /** The request sees the old epoch, but the key change ends first. */
    @Test
    void aKeyChangeAtTheSameTimeWins() throws Exception {
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<HttpResponse<String>> answer =
                    rows.asUser(
                            user,
                            tx -> {
                                TestVaults.raiseEpoch(tx);
                                Future<HttpResponse<String>> sent =
                                        thread.submit(() -> browser.get(OPEN));
                                RowLocks.untilOneWaits();
                                return sent;
                            });

            assertRefused(423, "vault_locked", answer.get());
        }
        assertEnded();
    }

    /** The session row is still there, so only the state of the account refuses. */
    @Test
    void aDeletionOfTheAccountAtTheSameTimeWins() throws Exception {
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<HttpResponse<String>> answer =
                    rows.asUser(
                            user,
                            tx -> {
                                tx.list(
                                        "SELECT 1 FROM vault.vault FOR NO KEY UPDATE",
                                        Binder.NONE,
                                        row -> row.getInt(1));
                                tx.update(
                                        "UPDATE vault.app_user SET state = 'CLOSING'", Binder.NONE);
                                Future<HttpResponse<String>> sent =
                                        thread.submit(() -> browser.get(OPEN));
                                RowLocks.untilOneWaits();
                                return sent;
                            });

            assertRefused(423, "vault_locked", answer.get());
        }
        assertEquals(0, opened.get());
        assertFalse(isInMemory());
    }

    /** An ended row waits for the sweep. */
    @ParameterizedTest
    @ValueSource(strings = {"idle_ends_at = now()", "idle_ends_at = now(), total_ends_at = now()"})
    void anEndedSessionOpensNothing(String end) throws Exception {
        SessionRows.set(user, end);

        assertRefused(423, "vault_locked", browser.get(OPEN, "X-Docvault-Activity", "user"));

        assertEquals(0, opened.get());
        assertEquals(1, sessions().size());
    }

    @Test
    void aLockedSessionOpensNothing() throws Exception {
        change("DELETE FROM session.vault_session");

        assertRefused(423, "vault_locked", browser.get(OPEN));

        assertEquals(0, opened.get());
    }

    /** The second look at the session is after the vault is in memory. */
    @Test
    void aSessionThatEndsWhileItsVaultOpensIsRefused() throws Exception {
        probe.onOpened = () -> change("DELETE FROM session.vault_session");

        assertRefused(423, "vault_locked", browser.get(OPEN));
    }

    @RepeatedTest(5)
    void requestsAtTheSameTimeOpenTheVaultOnce() throws Exception {
        int count = 4;
        CyclicBarrier together = new CyclicBarrier(count);
        List<Future<HttpResponse<String>>> answers = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(count)) {
            for (int i = 0; i < count; i++) {
                answers.add(
                        threads.submit(() -> {
                            together.await();
                            return browser.get(OPEN);
                        }));
            }
        }

        for (Future<HttpResponse<String>> answer : answers) {
            assertEquals(200, answer.get().statusCode(), answer.get()::body);
        }
        assertEquals(1, opened.get());
        assertEquals(1, sessions().size());
    }

    /** L61. The session is right, so its row stays for a later try. */
    @Test
    void withoutAPlaceTheSessionStays() throws Exception {
        for (int i = 0; i < PLACES; i++) {
            SessionCall.of(rows.add(), Duration.ofMinutes(1)).startAndKeep();
        }
        assertEquals(PLACES, vaults.openNow().size());

        assertRefused(503, "vault_capacity_reached", browser.get(OPEN));

        assertFalse(isInMemory());
        assertEquals(1, sessions().size());
        TestPlaces.free(vaults);
        assertEquals(200, browser.get(OPEN).statusCode());
    }

    /** The answer says nothing about the reason. Only our log has the alarm. */
    private void assertOnlyLocked(String... alarms) throws Exception {
        List<HttpResponse<String>> answers = new ArrayList<>();

        List<JsonObject> lines =
                LogLines.ofRequests(() -> answers.add(done(() -> browser.get(OPEN))));

        assertRefused(423, "vault_locked", answers.getFirst());
        assertEquals(List.of(alarms), alarms(lines));
    }

    /** The row is gone, so the next request finds no session and writes no line. */
    private void assertEnded(String... more) throws Exception {
        assertRefused(423, "vault_locked", browser.get(OPEN));
        assertEquals("LOCKED", browser.me().getString("appState"));
        assertEquals(List.of(), sessions());
        assertEquals(0, opened.get());
        assertFalse(isInMemory());
        List<String> log = SessionLog.of(rows, user);
        List<String> expected = new ArrayList<>();
        expected.add("VAULT_LOCKED UNLOCK_FAILED " + session.id());
        expected.addAll(List.of(more));
        assertEquals(expected, log.subList(1, log.size()));
    }

    static List<String> alarms(List<JsonObject> lines) {
        return lines.stream()
                .filter(line -> "security_alarm".equals(line.getString("event")))
                .map(line -> line.getString("failureCode"))
                .toList();
    }

    private void change(String sql) {
        int changed = users.asUser(user, tx -> tx.update(sql, Binder.NONE));
        assertEquals(1, changed, sql);
    }

    private List<SessionRow> sessions() {
        return SessionRow.of(rows, user);
    }

    private boolean isInMemory() {
        return vaults.openNow().contains(new VaultId(session.vault()));
    }
}
