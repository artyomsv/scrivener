package docvault.service.vault.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.OneConnection;
import docvault.service.db.RowLocks;
import docvault.service.db.Tx;
import docvault.service.db.Work;
import docvault.service.vault.VaultId;
import docvault.service.vault.VaultState;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The INSERT of the vault, also from two connections at the same time. */
@Covers({"FR-11", "NFR-10"})
class CreateVaultTest {

    private static final int ROUNDS = 20;
    private static final Duration LIMIT = Duration.ofSeconds(30);

    private static final VaultDao DAO = new VaultDao();

    private static TestUsers users;
    private static OneConnection first;
    private static OneConnection second;

    private String sub;

    /** Ends a transaction without a change. */
    private static final class Stopped extends RuntimeException {
        private static final long serialVersionUID = 1;
    }

    @BeforeAll
    static void connect() {
        users = new TestUsers();
        first = new OneConnection();
        second = new OneConnection();
    }

    @AfterAll
    static void close() {
        users.close();
        first.close();
        second.close();
    }

    @BeforeEach
    void addUser() {
        sub = newUser();
    }

    @Test
    void aNewVaultIsInSetupWithTheEpochOfTheFirstKey() {
        VaultId id = newId();

        assertTrue(create(first, sub, id));

        VaultRow vault = load(sub).orElseThrow();
        assertEquals(id, vault.ref().id());
        assertEquals(1, vault.ref().epoch());
        assertEquals(VaultState.SETUP, vault.state());
        assertEquals(1, vault.version());
    }

    @Test
    void aSecondVaultIsNotMadeAndChangesNothing() {
        VaultId id = newId();
        assertTrue(create(first, sub, id));

        assertFalse(create(first, sub, newId()));

        assertEquals(id, load(sub).orElseThrow().ref().id());
    }

    @Test
    void withoutAUserRowThereIsNoVault() {
        String unknown = users.add();

        assertFalse(create(first, unknown, newId()));

        assertEquals(Optional.empty(), load(unknown));
    }

    @Test
    void theVaultOfAnotherUserDoesNotCount() {
        VaultId ofA = newId();
        VaultId ofB = newId();
        String other = newUser();

        assertTrue(create(first, sub, ofA));
        assertEquals(Optional.empty(), load(other));
        assertTrue(create(first, other, ofB));

        assertEquals(ofA, load(sub).orElseThrow().ref().id());
        assertEquals(ofB, load(other).orElseThrow().ref().id());
    }

    /** Both transactions have seen that there is no vault before one of them makes it. */
    @Test
    void twoConnectionsAtTheSameTimeMakeOneVault() throws Exception {
        CyclicBarrier bothLooked = new CyclicBarrier(2);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < ROUNDS; round++) {
                String user = newUser();
                List<VaultId> ids = List.of(newId(), newId());
                List<Future<Boolean>> answers = new ArrayList<>();
                for (int number = 0; number < 2; number++) {
                    OneConnection connection = number == 0 ? first : second;
                    VaultId id = ids.get(number);
                    Work<Boolean> work = tx -> lookAndCreate(tx, id, bothLooked);
                    answers.add(threads.submit(() -> connection.asUser(user, work)));
                }

                boolean firstMadeIt = answers.getFirst().get();

                assertEquals(!firstMadeIt, answers.getLast().get());
                assertEquals(ids.get(firstMadeIt ? 0 : 1), load(user).orElseThrow().ref().id());
            }
        }
    }

    /** The second one waits for the first one, and that one ends without a vault. */
    @Test
    void theSecondConnectionMakesTheVaultWhenTheFirstOneFails() throws Exception {
        VaultId id = newId();
        CountDownLatch made = new CountDownLatch(1);
        CountDownLatch waits = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            Work<Boolean> failing =
                    tx -> {
                        assertTrue(DAO.create(tx, newId()));
                        made.countDown();
                        assertTrue(isOver(waits));
                        throw new Stopped();
                    };
            Future<Boolean> failed = threads.submit(() -> first.asUser(sub, failing));
            assertTrue(isOver(made));
            Future<Boolean> other = threads.submit(() -> create(second, sub, id));
            try {
                waitUntilOneWaits();
            } finally {
                waits.countDown();
            }

            assertTrue(other.get());
            assertEquals(Future.State.FAILED, failed.state());
            assertEquals(Stopped.class, failed.exceptionNow().getClass());
        }
        assertEquals(id, load(sub).orElseThrow().ref().id());
    }

    private static boolean lookAndCreate(Tx tx, VaultId id, CyclicBarrier bothLooked) {
        assertEquals(Optional.empty(), DAO.mine(tx));
        try {
            bothLooked.await(LIMIT.toSeconds(), TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (BrokenBarrierException | TimeoutException e) {
            throw new IllegalStateException(e);
        }
        return DAO.create(tx, id);
    }

    /** Each question runs a program in the container of the database, so this is no busy loop. */
    private static void waitUntilOneWaits() throws Exception {
        Instant end = Instant.now().plus(LIMIT);
        while (RowLocks.waiting() == 0) {
            assertTrue(Instant.now().isBefore(end), "nobody waits for the first connection");
        }
    }

    private static boolean isOver(CountDownLatch latch) {
        try {
            return latch.await(LIMIT.toSeconds(), TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static String newUser() {
        String user = users.add();
        users.addRow(user);
        return user;
    }

    private static VaultId newId() {
        return new VaultId(UUID.randomUUID());
    }

    private static boolean create(OneConnection connection, String user, VaultId id) {
        return connection.asUser(user, tx -> DAO.create(tx, id));
    }

    private static Optional<VaultRow> load(String user) {
        return first.asUser(user, DAO::myRow);
    }
}
