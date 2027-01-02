package docvault.service.vault;

import static docvault.service.vault.CheckSamples.GOOD_BODY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.Tx;
import docvault.service.db.Work;
import docvault.service.deletion.Deletions;
import docvault.service.deletion.dao.DeletionTaskDao;
import docvault.service.vault.CheckRules.Request;
import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.Decision.Refused;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.UnlockCheckDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;

/** Two requests with a check of one user, in two transactions that are open at the same time. */
@Covers({"FR-02", "NFR-12"})
class ChecksAtTheSameTimeTest {

    private static final int ROUNDS = 20;
    private static final UnlockCheckDao DAO = new UnlockCheckDao();
    private static final Request UNLOCK =
            new Request(CheckPurpose.UNLOCK, MethodKind.VAULT_CODE, Optional.empty());

    private static final String COUNT =
            "SELECT state || ' ' || count(*) FROM session.unlock_check GROUP BY state ORDER BY 1";

    private static TestVaults vaults;
    private static OneConnection first;
    private static OneConnection second;

    private final CyclicBarrier bothHaveBegun = new CyclicBarrier(2);
    private CheckOwner owner;
    private MethodId code;

    private interface Step {
        String in(Tx tx);
    }

    @BeforeAll
    static void connect() {
        vaults = new TestVaults();
        first = new OneConnection();
        second = new OneConnection();
    }

    @AfterAll
    static void close() {
        vaults.close();
        first.close();
        second.close();
    }

    @BeforeEach
    void addUser() {
        owner = new CheckOwner(vaults.add(), "TEST-login");
        code =
                vaults.asUser(
                        owner.sub(),
                        tx -> TestMethods.add(tx, MethodKind.VAULT_CODE, MethodState.ACTIVE));
    }

    @RepeatedTest(ROUNDS)
    void ofTwoStartsOneCheckStays() throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            List<Future<CheckView>> answers =
                    Stream.of(first, second)
                            .map(connection ->
                                    threads.submit(() -> {
                                        start.await(30, TimeUnit.SECONDS);
                                        return checksOf(connection).start(owner, false, UNLOCK);
                                    }))
                            .toList();
            for (Future<CheckView> answer : answers) {
                assertEquals(CheckState.STARTED, answer.get().state());
            }
        }

        assertEquals(List.of("EXPIRED 1", "STARTED 1"), counts());
    }

    @RepeatedTest(ROUNDS)
    void ofTwoKeysOnePasses() throws Exception {
        CheckId id = add();
        Step key = tx -> takeKey(tx, id);

        assertEquals(List.of("STATE_CONFLICT", "passed"), together(key, key));
        assertEquals(List.of("PASSED 1"), counts());
    }

    @RepeatedTest(ROUNDS)
    void ofTwoActionsOneUsesTheCheck() throws Exception {
        CheckId id = add();
        assertTrue(holds(tx -> DAO.pass(tx, id, owner.sid(), UnlockCheck.LIFE)));
        Step action = tx -> String.valueOf(DAO.use(tx, id, owner.sid(), CheckPurpose.UNLOCK));

        assertEquals(List.of("false", "true"), together(action, action));
        assertEquals(List.of("USED 1"), counts());
    }

    /** Both see nine failures before one of them is the tenth. */
    @RepeatedTest(ROUNDS)
    void twoLastTriesGiveOneFailure() throws Exception {
        for (int number = 1; number < FailureLimit.MAX_FAILED; number++) {
            CheckId failed = add();
            assertTrue(holds(tx -> DAO.fail(tx, failed, owner.sid())));
        }
        CheckId one = add();
        CheckId other = add();
        vaults.asUser(owner.sub(), tx -> tx.update("DELETE FROM vault.unlock_method", Binder.NONE));

        assertEquals(
                List.of("TOO_MANY_REQUESTS", "UNLOCK_FAILED"),
                together(tx -> takeKey(tx, one), tx -> takeKey(tx, other)));
        assertEquals(List.of("FAILED 10", "STARTED 1"), counts());
    }

    /** The answers in the order of the alphabet, because each of the two can be the first. */
    private List<String> together(Step one, Step other) throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            Future<String> a = threads.submit(() -> send(first, one));
            Future<String> b = threads.submit(() -> send(second, other));
            return Stream.of(a.get(), b.get()).sorted().toList();
        }
    }

    private String send(OneConnection connection, Step step) {
        return connection.asUser(
                owner.sub(),
                tx -> {
                    // The first statement, so both transactions have begun.
                    DAO.now(tx);
                    awaitTheOther();
                    return step.in(tx);
                });
    }

    private void awaitTheOther() {
        try {
            bothHaveBegun.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (BrokenBarrierException | TimeoutException e) {
            throw new IllegalStateException(e);
        }
    }

    private String takeKey(Tx tx, CheckId id) {
        return switch (checksOf(first).accept(tx, owner, false, id, GOOD_BODY)) {
            case Permitted<UnlockCheck> permitted ->
                    DAO.pass(tx, id, owner.sid(), UnlockCheck.LIFE) ? "passed" : "not passed";
            case Refused<UnlockCheck> refused -> refused.code().name();
        };
    }

    private boolean holds(Work<Boolean> work) {
        return vaults.asUser(owner.sub(), work);
    }

    private CheckId add() {
        CheckId id = new CheckId(UUID.randomUUID());
        return vaults.with(
                owner.sub(),
                (tx, vault) -> {
                    DAO.add(
                            tx,
                            vault,
                            id,
                            owner.sid(),
                            CheckPurpose.UNLOCK,
                            code,
                            UnlockCheck.LIFE);
                    return id;
                });
    }

    private UnlockChecks checksOf(OneConnection connection) {
        return new UnlockChecks(
                connection.of(owner::sub),
                new VaultDao(),
                new UnlockMethodDao(),
                DAO,
                new RestoredMethods(new Deletions(new DeletionTaskDao())));
    }

    private List<String> counts() {
        return vaults.asUser(
                owner.sub(), tx -> tx.list(COUNT, Binder.NONE, row -> row.getString(1)));
    }
}
