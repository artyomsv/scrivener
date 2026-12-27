package docvault.service.session.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.dao.AccessLogDao;
import docvault.service.db.Tx;
import docvault.service.session.SessionEnds;
import docvault.service.session.StoredSession;
import docvault.service.session.VaultSessionId;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.TwoTransactions;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Only the user and the login of a session find it, and only until it ends. */
@Covers("NFR-12")
class VaultSessionDaoTest {

    private static final VaultSessionDao DAO = new VaultSessionDao();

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

    /** Two requests of one session at the same time write one line together. */
    @Test
    void theSecondOneWaitsForASessionAndSeesWhatTheFirstOneWrote() throws Exception {
        String user = vaults.add();
        TestSession session = TestSession.lasting(HOUR);
        add(user, session, IDLE);
        AccessLogDao log = new AccessLogDao();
        AccessEvent opened =
                new AccessEvent(
                        AccessAction.DOCUMENT_OPENED,
                        Optional.empty(),
                        Optional.of(UUID.randomUUID()),
                        Optional.of(session.id().value()));

        try (TwoTransactions two = new TwoTransactions(vaults)) {
            assertTrue(
                    two.secondWaits(
                            user,
                            (tx, vault) -> {
                                assertEquals(Optional.of(session.id()), hold(tx, session));
                                assertFalse(log.has(tx, opened));
                                log.add(tx, opened);
                                return true;
                            },
                            (tx, vault) -> hold(tx, session).isPresent() && log.has(tx, opened)));
        }
    }

    @Test
    void nobodyElseHoldsASession() {
        String user = vaults.add();
        String b = vaults.add();
        TestSession session = TestSession.lasting(HOUR);
        TestSession ended = TestSession.lasting(ENDED);
        add(user, session, IDLE);
        add(user, ended, IDLE);

        assertTrue(vaults.asUser(b, tx -> hold(tx, session)).isEmpty(), "another user");
        TestSession otherLogin = session.withLogin("TEST-other");
        assertTrue(vaults.asUser(user, tx -> hold(tx, otherLogin)).isEmpty(), "another login");
        assertTrue(vaults.asUser(user, tx -> hold(tx, ended)).isEmpty(), "an ended one");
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

    private static Optional<VaultSessionId> hold(Tx tx, TestSession session) {
        return DAO.hold(tx, session.lookupId(), session.sid());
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
