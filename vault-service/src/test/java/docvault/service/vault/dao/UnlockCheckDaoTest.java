package docvault.service.vault.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.session.dao.VaultSessionSweepDao;
import docvault.service.vault.CheckId;
import docvault.service.vault.CheckPurpose;
import docvault.service.vault.CheckState;
import docvault.service.vault.MethodId;
import docvault.service.vault.StoredCheck;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** A check works once, only for its user, login and purpose. Also what the sweep leaves. */
@Covers("NFR-12")
class UnlockCheckDaoTest {

    private static final UnlockCheckDao DAO = new UnlockCheckDao();
    private static final VaultSessionSweepDao SWEEP = new VaultSessionSweepDao();

    private static final String LOGIN = "TEST-login";
    private static final MethodId METHOD = new MethodId(UUID.randomUUID());
    private static final Duration LIFE = Duration.ofMinutes(2);
    private static final Duration ENDED = Duration.ofSeconds(-1);
    private static final Duration WINDOW = Duration.ofMinutes(10);
    private static final Duration KEPT = Duration.ofMinutes(20);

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
    void aCheckWorksOnce() {
        String user = vaults.add();
        CheckId id = add(user, LIFE);
        StoredCheck started = check(user, id);
        assertEquals(CheckPurpose.EXPORT, started.purpose());
        assertEquals(METHOD, started.method());
        assertEquals(CheckState.STARTED, started.state());
        assertFalse(use(user, id, CheckPurpose.EXPORT), "the key did not come yet");

        assertTrue(pass(user, id, LIFE.multipliedBy(2)));
        StoredCheck passed = check(user, id);
        assertEquals(CheckState.PASSED, passed.state());
        assertTrue(passed.expiresAt().isAfter(started.expiresAt()), "the action gets a new time");
        assertFalse(pass(user, id, LIFE));
        assertFalse(fail(user, id));
        assertFalse(use(user, id, CheckPurpose.DELETE_ACCOUNT), "another purpose");

        assertTrue(use(user, id, CheckPurpose.EXPORT));
        assertEquals(CheckState.USED, check(user, id).state());
        assertFalse(use(user, id, CheckPurpose.EXPORT));
    }

    @Test
    void anOldCheckCannotGoOn() {
        String user = vaults.add();
        CheckId started = add(user, ENDED);
        CheckId passed = add(user, LIFE);
        assertTrue(pass(user, passed, ENDED));

        assertFalse(pass(user, started, LIFE));
        assertFalse(use(user, passed, CheckPurpose.EXPORT));
        assertEquals(CheckState.STARTED, check(user, started).state());
        assertEquals(CheckState.PASSED, check(user, passed).state());
    }

    @Test
    void onlyAStartedCheckOfTheUserIsEndedByANewerOne() {
        String a = vaults.add();
        String b = vaults.add();
        CheckId started = add(a, LIFE);
        CheckId passed = add(a, LIFE);
        CheckId ofB = add(b, LIFE);
        assertTrue(pass(a, passed, LIFE));

        assertEquals(0, end(a, "TEST-other", CheckPurpose.EXPORT));
        assertEquals(0, end(a, LOGIN, CheckPurpose.UNLOCK));
        assertEquals(1, end(a, LOGIN, CheckPurpose.EXPORT));
        assertEquals(0, end(a, LOGIN, CheckPurpose.EXPORT));

        assertEquals(CheckState.EXPIRED, check(a, started).state());
        assertEquals(CheckState.PASSED, check(a, passed).state());
        assertEquals(CheckState.STARTED, check(b, ofB).state());
        assertEquals(List.of(), failedAt(a));
    }

    @Test
    void anotherUserAndAnotherLoginDoNotFindACheck() {
        String a = vaults.add();
        String b = vaults.add();
        CheckId id = add(a, LIFE);
        String other = "TEST-other";

        assertTrue(vaults.asUser(b, tx -> DAO.mine(tx, id, LOGIN)).isEmpty());
        assertTrue(vaults.asUser(a, tx -> DAO.mine(tx, id, other)).isEmpty());
        assertFalse(pass(b, id, LIFE));
        assertFalse(fail(b, id));
        assertFalse(vaults.holds(a, (tx, vault) -> DAO.pass(tx, id, other, LIFE)));
        assertFalse(vaults.holds(a, (tx, vault) -> DAO.fail(tx, id, other)));

        assertTrue(pass(a, id, LIFE));
        assertFalse(use(b, id, CheckPurpose.EXPORT));
        assertFalse(vaults.holds(a, (tx, vault) -> DAO.use(tx, id, other, CheckPurpose.EXPORT)));
        assertTrue(use(a, id, CheckPurpose.EXPORT));
    }

    /** User B holds the proof of the vault of A, which no code can really do. */
    @Test
    void theVaultOfAnotherUserIsRefused() {
        String a = vaults.add();
        String b = vaults.add();
        VaultRef vaultOfA = vaults.load(a);

        Refusal refusal =
                assertThrows(Refusal.class, () -> vaults.asUser(b, tx -> add(tx, vaultOfA, LIFE)));
        assertEquals(ErrorCode.INTERNAL_ERROR, refusal.code());
    }

    /** The time of the failure counts, not the end time of the check. */
    @Test
    void onlyFailuresOfTheUserInTheWindowCount() {
        String a = vaults.add();
        String b = vaults.add();
        CheckId old = add(a, WINDOW);
        CheckId fresh = add(a, LIFE);
        add(a, LIFE);
        assertTrue(fail(a, old));
        assertTrue(fail(a, fresh));
        assertFalse(fail(a, fresh), "a check fails only once");
        assertEquals(2, failedAt(a).size());

        vaults.asUser(
                a,
                tx ->
                        tx.update(
                                "UPDATE session.unlock_check"
                                        + " SET ended_at = now() - interval '601 seconds'"
                                        + " WHERE id = ?",
                                statement -> statement.setObject(1, old.value())));

        assertEquals(1, failedAt(a).size());
        assertTrue(failedAt(a).getFirst().isBefore(check(a, fresh).expiresAt()));
        assertEquals(List.of(), failedAt(b));
    }

    /** An ended check stays longer than the window of L08. */
    @Test
    void theWorkerDeletesACheckOnlyAfterTheTimeToCountIt() {
        String a = vaults.add();
        String b = vaults.add();
        CheckId kept = add(a, KEPT.minusMinutes(1).negated());
        add(a, KEPT.plusMinutes(1).negated());
        add(b, KEPT.plusMinutes(1).negated());

        assertTrue(sweep() >= 2);

        assertEquals(1, rowsOf(a));
        assertEquals(0, rowsOf(b));
        assertEquals(CheckState.STARTED, check(a, kept).state());
        assertEquals(0, sweep());
    }

    private static CheckId add(String user, Duration life) {
        return vaults.with(user, (tx, vault) -> add(tx, vault, life));
    }

    private static CheckId add(Tx tx, VaultRef vault, Duration life) {
        CheckId id = new CheckId(UUID.randomUUID());
        DAO.add(tx, vault, id, LOGIN, CheckPurpose.EXPORT, METHOD, life);
        return id;
    }

    private static StoredCheck check(String user, CheckId id) {
        return vaults.asUser(user, tx -> DAO.mine(tx, id, LOGIN)).orElseThrow();
    }

    private static int end(String user, String login, CheckPurpose purpose) {
        return vaults.asUser(user, tx -> DAO.endStarted(tx, login, purpose));
    }

    private static boolean pass(String user, CheckId id, Duration life) {
        return vaults.asUser(user, tx -> DAO.pass(tx, id, LOGIN, life));
    }

    private static boolean fail(String user, CheckId id) {
        return vaults.asUser(user, tx -> DAO.fail(tx, id, LOGIN));
    }

    private static boolean use(String user, CheckId id, CheckPurpose purpose) {
        return vaults.asUser(user, tx -> DAO.use(tx, id, LOGIN, purpose));
    }

    private static List<Instant> failedAt(String user) {
        return vaults.asUser(user, tx -> DAO.failedAt(tx, WINDOW));
    }

    private static int sweep() {
        return vaults.asWorker(tx -> SWEEP.deleteOldChecks(tx, KEPT));
    }

    private static int rowsOf(String user) {
        return vaults.asUser(
                        user,
                        tx ->
                                tx.one(
                                        "SELECT count(*) FROM session.unlock_check",
                                        Binder.NONE,
                                        row -> row.getInt(1)))
                .orElseThrow();
    }
}
