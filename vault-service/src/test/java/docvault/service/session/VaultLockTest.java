package docvault.service.session;

import static docvault.service.session.RequestSessionTest.OPEN;
import static docvault.service.session.RequestSessionTest.activate;
import static docvault.service.session.RequestSessionTest.assertLocked;
import static docvault.service.session.RequestSessionTest.assertRefused;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.db.SessionRows;
import docvault.service.ops.TestCertificate;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.TestVaults;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-SES-03: "Lock now" ends the session of this browser, "Lock everywhere" all of the user. Also
 * the part of T-SES-05 about the logout.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-06", "NFR-02"})
class VaultLockTest {

    private static final Duration FRESH = Duration.ofMinutes(1);

    private static TestVaults users;

    @Inject OpenVaults vaults;

    private String a;
    private SessionCall desktop;
    private SessionCall phone;
    private UUID ofDesktop;
    private UUID ofPhone;

    /** What the log has before the lock. */
    private int before;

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
        desktop.startAndKeep();
        ofDesktop = SessionRow.of(users, a).getFirst().id();
        phone = SessionCall.of(a, FRESH);
        phone.startAndKeep();
        ofPhone = SessionRow.of(users, a).getLast().id();
        before = SessionLog.of(users, a).size();
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @Test
    void lockNowEndsOnlyTheSessionOfThisBrowser() throws Exception {
        assertDone(desktop.lock("THIS"));

        assertRefused(423, "vault_locked", desktop.get(OPEN));
        assertLocked(desktop.me());
        SessionCall.okay(phone.get(OPEN));
        assertTrue(isInMemory(a));
        assertEquals(List.of("VAULT_LOCKED USER_LOCK " + ofDesktop), newLines());

        assertDone(phone.lock("THIS"));
        assertRefused(423, "vault_locked", phone.get(OPEN));
        assertFalse(isInMemory(a));
    }

    @Test
    void lockEverywhereEndsAllSessionsOfTheUserAndNoOther() throws Exception {
        String b = users.add();
        activate(users, b);
        SessionCall browserOfB = SessionCall.of(b, FRESH);
        browserOfB.startAndKeep();

        assertDone(desktop.lock("ALL"));

        for (SessionCall browser : List.of(desktop, phone)) {
            assertRefused(423, "vault_locked", browser.get(OPEN));
        }
        assertFalse(isInMemory(a));
        assertEquals(
                List.of(
                        "VAULT_LOCKED USER_LOCK_ALL " + ofDesktop,
                        "VAULT_LOCKED USER_LOCK_ALL " + ofPhone),
                newLines().stream().sorted(this::byBrowser).toList());
        SessionCall.okay(browserOfB.get(OPEN));
    }

    /** B has the cookie of A. The lock deletes it in the browser of B, and that is all. */
    @ParameterizedTest
    @ValueSource(strings = {"THIS", "ALL"})
    void anotherUserEndsNoSessionOfA(String scope) throws Exception {
        String b = users.add();
        SessionCall browserOfB = SessionCall.of(b, FRESH);
        browserOfB.keep(desktop.startAndKeep());
        List<UUID> sessions = SessionRow.of(users, a).stream().map(SessionRow::id).toList();
        List<String> log = SessionLog.of(users, a);

        assertDone(browserOfB.lock(scope));

        assertEquals(sessions, SessionRow.of(users, a).stream().map(SessionRow::id).toList());
        assertEquals(log, SessionLog.of(users, a));
        assertEquals(List.of(), SessionLog.of(users, b));
        SessionCall.okay(desktop.get(OPEN));
    }

    /** The use holds the key. The lock answers, and the key goes when the use has ended. */
    @Test
    void theLockDoesNotWaitForARunningUse() throws Exception {
        BlockedUse<byte[]> running =
                new BlockedUse<>(
                        vaults,
                        new VaultId(vaultOf(a)),
                        (tx, ref, vault) -> TestMemory.keyArray(vault));

        assertDone(desktop.lock("ALL"));

        assertRefused(423, "vault_locked", desktop.get(OPEN));
        assertEquals(List.of(), SessionRow.of(users, a));
        assertFalse(isInMemory(a));
        byte[] key = running.end();
        // Waits max 5 seconds (L04), else it is a fault.
        TestPlaces.free(vaults);
        assertArrayEquals(new byte[32], key);
    }

    /** Both orders are right. But no vault stays in memory without a session. */
    @RepeatedTest(5)
    void aLockAndAnUnlockAtTheSameTimeLeaveNoVaultWithoutASession() throws Exception {
        CyclicBarrier together = new CyclicBarrier(2);
        SessionCall tablet = SessionCall.of(a, FRESH);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            Future<HttpResponse<String>> lock =
                    threads.submit(() -> {
                        together.await();
                        return desktop.lock("ALL");
                    });
            Future<HttpResponse<String>> unlock =
                    threads.submit(() -> {
                        together.await();
                        return tablet.start();
                    });
            assertDone(lock.get());
            HttpResponse<String> answer = unlock.get();
            assertTrue(List.of(200, 423).contains(answer.statusCode()), answer::body);
            if (answer.statusCode() == 200) {
                tablet.keep(SessionCall.valueOf(answer));
            }
        }

        List<UUID> left = SessionRow.of(users, a).stream().map(SessionRow::id).toList();
        assertFalse(left.contains(ofDesktop) || left.contains(ofPhone));
        assertTrue(left.size() <= 1);
        if (left.isEmpty()) {
            assertFalse(isInMemory(a));
        }
        for (SessionCall ended : List.of(desktop, phone)) {
            assertRefused(423, "vault_locked", ended.get(OPEN));
        }
        boolean isOpen = tablet.get(OPEN).statusCode() == 200;
        assertEquals(isInMemory(a), isOpen);
    }

    @ParameterizedTest
    @ValueSource(strings = {"THIS", "ALL"})
    void withoutAnOpenVaultTheAnswerIsTheSame(String scope) throws Exception {
        String user = users.add();
        SessionCall browser = SessionCall.of(user, FRESH);

        assertDone(browser.lock(scope));

        assertEquals(List.of(), SessionLog.of(users, user));
    }

    @Test
    void withoutAScopeNothingEnds() throws Exception {
        assertRefused(400, "invalid_field", desktop.send("/api/vault/lock", "{}"));

        SessionCall.okay(desktop.get(OPEN));
    }

    /** The time was over, or the login was another one, before the person locked. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "THIS | idle_ends_at = now() | IDLE",
                "THIS | idle_ends_at = now(), total_ends_at = now() | TOTAL",
                "THIS | sid = 'TEST-older' | LOGIN_CHANGED",
                "ALL | idle_ends_at = now() | IDLE",
                "ALL | idle_ends_at = now(), total_ends_at = now() | TOTAL",
                "ALL | sid = 'TEST-older' | USER_LOCK_ALL"
            })
    void theLogHasTheTrueReason(String scope, String change, String reason) throws Exception {
        SessionRows.set(a, change);

        assertDone(desktop.lock(scope));

        assertTrue(newLines().contains("VAULT_LOCKED " + reason + " " + ofDesktop));
        assertEquals(scope.equals("ALL") ? 2 : 1, newLines().size());
    }

    /** When the browser gets the answer, the sessions have already ended. */
    @Test
    void aLogoutEndsOnlyTheSessionsOfItsLogin() throws Exception {
        assertEquals(302, desktop.get("/api/auth/logout").statusCode());

        assertEquals(
                List.of(ofPhone), SessionRow.of(users, a).stream().map(SessionRow::id).toList());
        assertEquals(List.of("VAULT_LOCKED LOGOUT " + ofDesktop), newLines());
        SessionCall.okay(phone.get(OPEN));

        assertEquals(302, phone.get("/api/auth/logout").statusCode());
        assertEquals(List.of(), SessionRow.of(users, a));
        assertFalse(isInMemory(a));
    }

    private static void assertDone(HttpResponse<String> answer) {
        assertEquals(204, answer.statusCode(), answer::body);
        List<String> cookies = SessionCall.vaultCookies(answer);
        assertEquals(1, cookies.size());
        String cookie = cookies.getFirst();
        assertTrue(cookie.startsWith("__Host-docvault=;"), "the vault cookie has no value");
        assertTrue(cookie.contains("Max-Age=0;"), "the browser deletes it");
    }

    private List<String> newLines() {
        List<String> log = SessionLog.of(users, a);
        return log.subList(before, log.size());
    }

    private int byBrowser(String one, String other) {
        return Boolean.compare(
                one.endsWith(ofPhone.toString()), other.endsWith(ofPhone.toString()));
    }

    private boolean isInMemory(String user) {
        return vaults.openNow().contains(new VaultId(vaultOf(user)));
    }

    private static UUID vaultOf(String user) {
        return users.load(user).id().value();
    }
}
