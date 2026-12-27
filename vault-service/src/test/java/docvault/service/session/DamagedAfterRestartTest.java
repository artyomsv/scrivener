package docvault.service.session;

import static docvault.service.session.RequestSessionTest.OPEN;
import static docvault.service.session.RequestSessionTest.assertRefused;
import static docvault.service.session.SessionAfterRestartTest.alarms;
import static org.junit.jupiter.api.Assertions.assertEquals;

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
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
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
 * Somebody changed the database while the service was away (docs/spec/01, sections 6.2 and 11.3).
 * The vault stays closed, and its user learns the reason.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-02", "FR-06", "NFR-02"})
class DamagedAfterRestartTest {

    private static final String COOKIE = "__Host-docvault";

    private static final String OTHER_KEY =
            "UPDATE vault.unlock_method SET public_key = decode(repeat('00', 32), 'hex')"
                    + " WHERE kind = 'RECOVERY_KEY'";

    private static final String LOCK_METHODS =
            "LOCK TABLE vault.unlock_method IN ACCESS EXCLUSIVE MODE";

    private static TestUsers users;
    private static TestVaults rows;

    @Inject OpenVaults vaults;
    @Inject SessionProbe probe;

    private final AtomicInteger opened = new AtomicInteger();

    private String user;
    private TestBrowser browser;
    private UUID session;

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
        session = SessionRow.of(rows, user).getFirst().id();
        TestPlaces.free(vaults);
        probe.onOpened = opened::incrementAndGet;
    }

    @AfterEach
    void closeTheVaults() {
        probe.onOpened = () -> {};
        TestPlaces.free(vaults);
    }

    /** What a person can change who can only write to the database. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                OTHER_KEY,
                "DELETE FROM vault.unlock_method WHERE kind = 'RECOVERY_KEY'",
                "UPDATE vault.vault SET method_list_check = decode(repeat('00', 32), 'hex')",
                "UPDATE vault.vault SET locked_content = set_byte(locked_content, 20,"
                        + " get_byte(locked_content, 20) # 1)",
                "UPDATE vault.data_key SET locked_key = set_byte(locked_key, 20,"
                        + " get_byte(locked_key, 20) # 1)",
                "DELETE FROM vault.data_key"
            })
    void aChangedVaultStaysClosed(String change) throws Exception {
        change(change);
        List<HttpResponse<String>> answers = new ArrayList<>();

        List<JsonObject> lines =
                LogLines.ofRequests(() -> answers.add(done(() -> browser.get(OPEN))));

        assertRefused(409, "method_list_damaged", answers.getFirst());
        assertEquals(List.of("method_list_damaged"), alarms(lines));
        assertEquals(
                List.of("VAULT_LOCKED UNLOCK_FAILED " + session, "SECURITY_ALARM - " + session),
                logAfterTheUnlock());
        assertClosed();
        assertRefused(423, "vault_locked", browser.get(OPEN));
    }

    /** The session is gone, but the next unlock says the same as the request before. */
    @Test
    void theNextUnlockMeetsTheSameTest() throws Exception {
        change(OTHER_KEY);
        assertRefused(409, "method_list_damaged", browser.get(OPEN));
        assertRefused(423, "vault_locked", browser.get(OPEN));

        HttpResponse<String> answer = TestUnlock.tryCode(browser);

        assertRefused(409, "method_list_damaged", answer);
        assertEquals(List.of(), SessionCall.vaultCookies(answer));
        assertClosed();
        assertEquals(
                List.of(
                        "VAULT_LOCKED UNLOCK_FAILED " + session,
                        "SECURITY_ALARM - " + session,
                        "SECURITY_ALARM -"),
                logAfterTheUnlock());
    }

    /** Only the login and the cookie of this session together show the damage. */
    @Test
    void nobodyElseLearnsOfTheDamage() throws Exception {
        change(OTHER_KEY);

        assertEquals(401, TestBrowser.open().get(OPEN).statusCode());
        assertRefused(423, "vault_locked", login().get(OPEN));

        assertEquals(1, SessionRow.of(rows, user).size());
        assertEquals(List.of(), logAfterTheUnlock());
        assertRefused(409, "method_list_damaged", browser.get(OPEN));
    }

    /** The cookie in another login is an alarm of its own, with or without a damage. */
    @Test
    void theCookieInAnotherLoginDoesNotShowTheDamage() throws Exception {
        change(OTHER_KEY);
        TestBrowser other = login();
        other.keep(COOKIE, browser.cookie(COOKIE));

        assertRefused(423, "vault_locked", other.get(OPEN));

        assertEquals(
                List.of("VAULT_LOCKED LOGIN_CHANGED " + session, "SECURITY_ALARM - " + session),
                logAfterTheUnlock());
        assertClosed();
    }

    /** The alarm is committed before the answer. The other requests find no session any more. */
    @RepeatedTest(5)
    void requestsAtTheSameTimeNeverOpenADamagedVault() throws Exception {
        change(OTHER_KEY);

        List<Integer> statuses = atTheSameTime();

        assertEquals(List.of(409, 423, 423, 423), statuses, "one request ended the session");
        assertOneAlarm();
    }

    @RepeatedTest(5)
    void requestsAtTheSameTimeGiveOneAlarmForAChangedSession() throws Exception {
        SessionRows.set(user, "total_ends_at = total_ends_at + interval '1 second'");

        assertEquals(List.of(423, 423, 423, 423), atTheSameTime());

        assertOneAlarm();
    }

    /**
     * Another request opens the vault after this one has looked for it. A lock of the table that
     * the tests of the key read first gives the time for it.
     */
    @Test
    void aVaultThatIsOpenWithAnotherKeyIsDamaged() throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            Future<HttpResponse<String>> answer =
                    rows.asUser(
                            user,
                            tx -> {
                                tx.update(LOCK_METHODS, Binder.NONE);
                                Future<HttpResponse<String>> sent =
                                        threads.submit(() -> browser.get(OPEN));
                                RowLocks.untilOneWaits();
                                VaultRef vault = TestVaults.mine(tx);
                                // This thread has a transaction, and the opening needs its own.
                                Future<?> other =
                                        threads.submit(() ->
                                                vaults.open(
                                                        vault,
                                                        user,
                                                        VaultKeys.only(SessionProbe.KEY),
                                                        () -> {}));
                                done(other::get);
                                return sent;
                            });

            assertRefused(409, "method_list_damaged", answer.get());
        }
        assertEquals(1, opened.getAndSet(0));
        assertOneAlarm();
    }

    /** The status of each answer, the lowest one first. */
    private List<Integer> atTheSameTime() throws Exception {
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

        List<Integer> statuses = new ArrayList<>();
        for (Future<HttpResponse<String>> answer : answers) {
            statuses.add(answer.get().statusCode());
        }
        return statuses.stream().sorted().toList();
    }

    private void assertOneAlarm() {
        assertEquals(
                List.of("VAULT_LOCKED UNLOCK_FAILED " + session, "SECURITY_ALARM - " + session),
                logAfterTheUnlock());
        assertClosed();
    }

    private void assertClosed() {
        assertEquals(List.of(), SessionRow.of(rows, user));
        assertEquals(0, opened.get());
        assertEquals(Set.of(), vaults.openNow());
    }

    /** The first line is the unlock before the restart. */
    private List<String> logAfterTheUnlock() {
        List<String> log = SessionLog.of(rows, user);
        return log.subList(1, log.size());
    }

    /** Another login of the same user, without a vault cookie. */
    private TestBrowser login() throws Exception {
        String sid = "TEST-" + UUID.randomUUID();
        return TestBrowser.open().logIn(TestBrowser.person(user, sid), "");
    }

    private void change(String sql) {
        int changed = users.asUser(user, tx -> tx.update(sql, Binder.NONE));
        assertEquals(1, changed, sql);
    }

    /** For a place that permits no checked exception. */
    static <T> T done(Callable<T> work) {
        try {
            return work.call();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
