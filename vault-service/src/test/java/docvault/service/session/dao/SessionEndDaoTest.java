package docvault.service.session.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.accesslog.LockReason;
import docvault.service.db.Binder;
import docvault.service.session.EndedSession;
import docvault.service.session.MismatchedSession;
import docvault.service.session.StoredSession;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.TestVaults;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Which rows each end of a session takes, with the user role and with the worker role. */
@Covers({"FR-06", "NFR-12"})
class SessionEndDaoTest {

    private static final VaultSessionDao DAO = new VaultSessionDao();
    private static final VaultSessionSweepDao SWEEP = new VaultSessionSweepDao();

    private static final Duration IDLE = Duration.ofMinutes(15);
    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration ENDED = Duration.ofSeconds(-1);

    private static TestVaults vaults;

    @BeforeAll
    static void connect() {
        vaults = new TestVaults();
    }

    @AfterAll
    static void close() {
        vaults.close();
    }

    /** The own login keeps its session, and so does each session of somebody else. */
    @Test
    void anotherLoginOfTheUserEndsOnlyTheSessionOfItsCookie() {
        String a = vaults.add();
        String b = vaults.add();
        TestSession session = TestSession.lasting(HOUR);
        TestSession ended = TestSession.lasting(HOUR);
        add(a, session, IDLE);
        add(a, TestSession.lasting(HOUR), IDLE);
        add(a, ended, ENDED);

        assertTrue(endOfAnotherLogin(a, session).isEmpty(), "the own login");
        assertTrue(endOfAnotherLogin(b, session.withLogin("TEST-other")).isEmpty(), "B");
        assertTrue(endOfAnotherLogin(a, ended.withLogin("TEST-other")).isEmpty(), "ended");
        assertEquals(3, rowsOf(a));

        assertEquals(
                Optional.of(new MismatchedSession(session.id(), vaultOf(a))),
                endOfAnotherLogin(a, session.withLogin("TEST-other")));
        assertEquals(2, rowsOf(a));
        assertTrue(endOfAnotherLogin(a, session.withLogin("TEST-other")).isEmpty(), "again");
    }

    @Test
    void theWorkerEndsOnlyTheSessionOfAnotherUserWithThisCookie() {
        String a = vaults.add();
        String b = vaults.add();
        TestSession session = TestSession.lasting(HOUR);
        TestSession ended = TestSession.lasting(HOUR);
        add(a, session, IDLE);
        add(a, TestSession.lasting(HOUR), IDLE);
        add(a, ended, ENDED);

        assertTrue(endOfAnotherUser(a, session).isEmpty(), "the own user");
        assertTrue(endOfAnotherUser(b, ended).isEmpty(), "ended");
        assertTrue(endOfAnotherUser(b, TestSession.lasting(HOUR)).isEmpty(), "another cookie");
        assertEquals(3, rowsOf(a));

        assertEquals(
                Optional.of(new MismatchedSession(session.id(), vaultOf(a))),
                endOfAnotherUser(b, session));
        assertEquals(2, rowsOf(a));
    }

    @Test
    void theWorkerFindsEachUserWithAnEndedSessionAndTheUserDeletesIt() {
        String a = vaults.add();
        String b = vaults.add();
        TestSession open = TestSession.lasting(HOUR);
        add(a, open, IDLE);
        TestSession idle = TestSession.lasting(HOUR);
        add(a, idle, ENDED);
        TestSession total = TestSession.lasting(ENDED);
        add(b, total, IDLE);

        List<VaultId> inUse = vaults.asWorker(SWEEP::vaultsInUse);
        assertTrue(inUse.contains(vaultOf(a)));
        assertFalse(inUse.contains(vaultOf(b)));

        assertTrue(vaults.asWorker(SWEEP::usersWithEnded).containsAll(List.of(a, b)));

        assertEquals(List.of(ended(a, idle, LockReason.IDLE)), deleteTimedOut(a));
        assertEquals(1, rowsOf(b), "the row of another user");
        assertEquals(List.of(ended(b, total, LockReason.TOTAL)), deleteTimedOut(b));

        assertEquals(1, rowsOf(a));
        assertTrue(valid(a, open).isPresent());
        List<String> left = vaults.asWorker(SWEEP::usersWithEnded);
        assertFalse(left.contains(a) || left.contains(b));
        assertEquals(List.of(), deleteTimedOut(a));
    }

    /** Another user can have a login with the same "sid" only by a fault, and is still safe. */
    @Test
    void aLogoutEndsAllSessionsOfThisUserAndThisLogin() {
        String a = vaults.add();
        String b = vaults.add();
        TestSession first = TestSession.lasting(HOUR);
        TestSession second = TestSession.lasting(HOUR);
        TestSession otherLogin = TestSession.lasting(HOUR).withLogin("TEST-other");
        TestSession ofB = TestSession.lasting(HOUR);
        add(a, first, IDLE);
        add(a, second, IDLE);
        add(a, otherLogin, IDLE);
        add(b, ofB, IDLE);

        List<EndedSession> ended = vaults.asUser(a, tx -> DAO.deleteOfLogin(tx, first.sid()));

        assertEquals(
                Set.of(ended(a, first, LockReason.LOGOUT), ended(a, second, LockReason.LOGOUT)),
                Set.copyOf(ended));
        assertTrue(valid(a, otherLogin).isPresent());
        assertTrue(valid(b, ofB).isPresent());
    }

    @Test
    void lockEverywhereEndsAllSessionsOfThisUserOnly() {
        String a = vaults.add();
        String b = vaults.add();
        TestSession session = TestSession.lasting(HOUR);
        TestSession otherLogin = TestSession.lasting(HOUR).withLogin("TEST-other");
        add(a, session, IDLE);
        add(a, otherLogin, IDLE);
        add(b, TestSession.lasting(HOUR), IDLE);

        List<EndedSession> ended =
                vaults.asUser(a, tx -> DAO.deleteAll(tx, LockReason.USER_LOCK_ALL));

        assertEquals(
                Set.of(
                        ended(a, session, LockReason.USER_LOCK_ALL),
                        ended(a, otherLogin, LockReason.USER_LOCK_ALL)),
                Set.copyOf(ended));
        assertEquals(1, rowsOf(b));
    }

    private static void add(String user, TestSession session, Duration idle) {
        vaults.with(
                user,
                (tx, vault) -> {
                    DAO.add(tx, vault, session.row(), idle);
                    return vault;
                });
    }

    private static Optional<StoredSession> valid(String user, TestSession session) {
        return vaults.asUser(user, tx -> DAO.valid(tx, session.lookupId(), session.sid()));
    }

    private static VaultId vaultOf(String user) {
        return vaults.load(user).id();
    }

    private static List<EndedSession> deleteTimedOut(String user) {
        return vaults.asUser(user, DAO::deleteTimedOut);
    }

    private static EndedSession ended(String user, TestSession session, LockReason reason) {
        return new EndedSession(session.id(), vaultOf(user), reason);
    }

    private static int rowsOf(String user) {
        return vaults.asUser(
                        user,
                        tx ->
                                tx.one(
                                        "SELECT count(*) FROM session.vault_session",
                                        Binder.NONE,
                                        row -> row.getInt(1)))
                .orElseThrow();
    }

    private static Optional<MismatchedSession> endOfAnotherLogin(String user, TestSession session) {
        return vaults.asUser(
                user, tx -> DAO.deleteOfAnotherLogin(tx, session.lookupId(), session.sid()));
    }

    private static Optional<MismatchedSession> endOfAnotherUser(String user, TestSession session) {
        return vaults.asWorker(tx -> SWEEP.deleteOfAnotherUser(tx, session.lookupId(), user));
    }
}
