package docvault.service.session.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.session.MismatchedSession;
import docvault.service.session.SessionEnds;
import docvault.service.session.StoredSession;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Only the user and the login of a session find it, and only until it ends. Also the sweep. */
@Covers("NFR-12")
class VaultSessionDaoTest {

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

    @Test
    void onlyItsUserAndItsLoginFindASession() {
        String a = vaults.add();
        String b = vaults.add();
        TestSession session = TestSession.lasting(HOUR);
        add(a, session, IDLE);

        StoredSession found = valid(a, session).orElseThrow();
        assertEquals(session.id(), found.id());
        assertEquals(vaultOf(a), found.vault());
        assertEquals(1, found.epoch());
        assertEquals(session.totalEndsAt(), found.ends().totalEndsAt());
        assertTrue(found.ends().idleEndsAt().isBefore(session.totalEndsAt()));

        assertTrue(valid(b, session).isEmpty(), "another user");
        assertTrue(valid(a, session.withLogin("TEST-other")).isEmpty(), "another login");
        assertTrue(valid(a, TestSession.lasting(HOUR)).isEmpty(), "another cookie");
        assertTrue(keepOpen(b, session, HOUR).isEmpty(), "another user");
        assertTrue(keepOpen(a, session.withLogin("TEST-other"), HOUR).isEmpty(), "another login");
        assertEquals(found, valid(a, session).orElseThrow());
    }

    /** User B holds the proof of the vault of A, which no code can really do. */
    @Test
    void theVaultOfAnotherUserIsRefused() {
        String a = vaults.add();
        String b = vaults.add();

        assertRefused(ErrorCode.INTERNAL_ERROR, b, vaults.load(a));
    }

    @Test
    void theIdleEndIsNeverBehindTheTotalEnd() {
        String user = vaults.add();
        TestSession session = TestSession.lasting(IDLE);
        add(user, session, HOUR);

        SessionEnds ends = valid(user, session).orElseThrow().ends();
        assertEquals(session.totalEndsAt(), ends.idleEndsAt());
        assertEquals(session.totalEndsAt(), ends.totalEndsAt());
        assertTrue(keepOpen(user, session, HOUR).isEmpty(), "there is nothing to gain");
    }

    @Test
    void anActionOfTheUserMovesOnlyTheIdleEnd() {
        String user = vaults.add();
        TestSession session = TestSession.lasting(HOUR);
        add(user, session, IDLE);
        SessionEnds before = valid(user, session).orElseThrow().ends();

        assertTrue(keepOpen(user, session, IDLE).isEmpty(), "a gain below 15 seconds");
        assertEquals(before, valid(user, session).orElseThrow().ends());

        SessionEnds after = keepOpen(user, session, IDLE.plusSeconds(60)).orElseThrow();
        assertTrue(after.idleEndsAt().isAfter(before.idleEndsAt().plusSeconds(59)));
        assertEquals(before.totalEndsAt(), after.totalEndsAt());
        assertEquals(after, valid(user, session).orElseThrow().ends());
    }

    @Test
    void anEndedSessionIsNotFoundAndCannotComeBack() {
        String user = vaults.add();
        TestSession idle = TestSession.lasting(HOUR);
        TestSession total = TestSession.lasting(ENDED);
        add(user, idle, ENDED);
        add(user, total, IDLE);

        for (TestSession session : List.of(idle, total)) {
            assertTrue(valid(user, session).isEmpty());
            assertTrue(keepOpen(user, session, IDLE).isEmpty());
            assertTrue(valid(user, session).isEmpty());
        }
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
    void theWorkerDeletesOnlyEndedSessionsOfAllUsers() {
        String a = vaults.add();
        String b = vaults.add();
        TestSession open = TestSession.lasting(HOUR);
        add(a, open, IDLE);
        add(a, TestSession.lasting(HOUR), ENDED);
        add(b, TestSession.lasting(ENDED), IDLE);

        List<VaultId> inUse = vaults.asWorker(SWEEP::vaultsInUse);
        assertTrue(inUse.contains(vaultOf(a)));
        assertFalse(inUse.contains(vaultOf(b)));

        assertTrue(sweep() >= 2);

        assertEquals(1, rowsOf(a));
        assertEquals(0, rowsOf(b));
        assertTrue(valid(a, open).isPresent());
        assertEquals(0, sweep());
    }

    /** The worker role has no right to write a row. */
    @Test
    void theWorkerCannotMakeASession() {
        String user = vaults.add();
        VaultRef vault = vaults.load(user);

        assertThrows(
                Refusal.class,
                () ->
                        vaults.asWorker(tx -> {
                            DAO.add(tx, vault, TestSession.lasting(HOUR).row(), IDLE);
                            return vault;
                        }));
    }

    @Test
    void anOldEpochIsRefusedAndASecondTryWithTheNewOneIsGood() {
        String user = vaults.add();
        VaultRef old = vaults.load(user);
        vaults.asUser(user, TestVaults::raiseEpoch);

        assertRefused(ErrorCode.KEY_CHANGE_RUNNING, user, old);

        TestSession session = TestSession.lasting(HOUR);
        AtomicInteger runs = new AtomicInteger();
        vaults.asUser(
                user,
                tx -> {
                    VaultRef vault = runs.getAndIncrement() == 0 ? old : TestVaults.mine(tx);
                    DAO.add(tx, vault, session.row(), IDLE);
                    return vault;
                });
        assertEquals(2, runs.get());
        assertEquals(2, valid(user, session).orElseThrow().epoch());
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

    private static Optional<SessionEnds> keepOpen(String user, TestSession session, Duration idle) {
        return vaults.asUser(user, tx -> DAO.keepOpen(tx, session.lookupId(), session.sid(), idle));
    }

    private static VaultId vaultOf(String user) {
        return vaults.load(user).id();
    }

    private static int sweep() {
        return vaults.asWorker(SWEEP::deleteEnded);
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

    private static void assertRefused(ErrorCode code, String user, VaultRef vault) {
        Refusal refusal =
                assertThrows(
                        Refusal.class,
                        () ->
                                vaults.asUser(
                                        user,
                                        tx -> {
                                            DAO.add(
                                                    tx,
                                                    vault,
                                                    TestSession.lasting(HOUR).row(),
                                                    IDLE);
                                            return vault;
                                        }));
        assertEquals(code, refusal.code());
    }
}
