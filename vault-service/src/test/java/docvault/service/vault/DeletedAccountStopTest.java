package docvault.service.vault;

import static docvault.service.vault.AccountCall.answerOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.ContentPart;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.RowLocks;
import docvault.service.db.Tx;
import docvault.service.deletion.AccountRound;
import docvault.service.deletion.DeletionRound;
import docvault.service.log.LogLines;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.StoreFault;
import docvault.service.storage.TestStorage;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.VaultClosingDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** A stop, a fault and other work during the steps LOCKED_OUT and KEYS of a deleted account. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-16", "NFR-55"})
class DeletedAccountStopTest {

    /** No code of the service catches it, so what is left is the same as after the end. */
    private static final class Stopped extends Error {
        private static final long serialVersionUID = 1;
    }

    /** The state of the user and of the task at one moment. */
    private static final String BOTH =
            """
            SELECT concat_ws(' ', u.state, t.step, t.state)
              FROM vault.app_user u JOIN vault.deletion_task t ON t.sub = u.sub
            """;

    /** All that a line about a deletion can have. */
    private static final Set<String> FIELDS =
            Set.of(
                    "ts",
                    "level",
                    "service",
                    "version",
                    "event",
                    "count",
                    "failureCode",
                    "errorClass",
                    "errorAt");

    /** Shorter than the lock limit of the role. */
    private static final long SECONDS = 4;

    private static UnlockUsers users;

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;
    @Inject AccountRound round;

    private TestFlag flag;
    private ClosingAccount account;
    private User user;

    @BeforeAll
    static void connect() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @BeforeEach
    void turnTheFlagOn() throws Exception {
        flag = TestFlag.on(Features.ACCOUNT_DELETION);
        account = ClosingAccount.add(users, storage.deleted);
        user = account.user();
    }

    @AfterEach
    void closeTheVaults() {
        storage.deleted.fault = Optional.empty();
        storage.deleted.before = () -> {};
        flag.close();
        TestPlaces.free(vaults);
    }

    /** The run has read the task before the cancel is in the database. */
    @Test
    void aCancelAtTheSameTimeWins() throws Exception {
        account.askAndWait();

        whileARoundWaits(tx ->
                change(
                        tx,
                        "UPDATE vault.deletion_task SET state = 'CANCELLED', finished_at = now()"));

        account.assertNothingHappened("NEW CANCELLED");
    }

    /**
     * Without a vault, only the row of the task is between them. PostgreSQL gives a row to the one
     * that waited first.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void withoutAVaultTheStartOrTheCancelWins(boolean isStartFirst) throws Exception {
        String sub = users.users.add();
        AccountCall browser = AccountCall.withAFreshLogin(sub);
        answerOf(202, browser.delete());
        users.connection.asUser(sub, tx -> DeletionRound.letPass(tx, ClosingAccount.WAIT));
        Callable<Integer> start =
                () -> {
                    round.run(sub);
                    return 0;
                };
        Callable<Integer> cancel = () -> browser.cancel().statusCode();

        List<Integer> answers =
                isStartFirst ? bothWait(sub, start, cancel) : bothWait(sub, cancel, start);

        assertEquals(isStartFirst ? List.of(0, 409) : List.of(200, 0), answers);
        assertEquals(
                List.of(isStartFirst ? "CLOSING KEYS RUNNING" : "ACTIVE NEW CANCELLED"),
                users.connection.asUser(
                        sub, tx -> tx.list(BOTH, Binder.NONE, row -> row.getString(1))));
    }

    /**
     * The step waits until nobody works with the vault. The round does not wait, because the
     * deletions of others come after it. After LOCKED_OUT the database refuses a new key, so the
     * other work only holds the vault then.
     */
    @ParameterizedTest
    @CsvSource({"false, false", "true, false", "false, true", "true, true"})
    void aStepComesAgainAfterWorkWithTheVault(boolean isLockedOut, boolean isLate)
            throws Exception {
        account.askAndWait();
        if (isLate) {
            account.letPass(25 * 60);
        }
        if (isLockedOut) {
            assertThrows(Stopped.class, () -> round.run(user.sub, stopAtTheKeys()));
        }
        String before = user.texts(ClosingAccount.TASK).getFirst();

        List<JsonObject> lines =
                users.connection.asUser(
                        user.sub,
                        tx -> {
                            if (isLockedOut) {
                                assertTrue(new VaultDao().lockMyRow(tx).isPresent());
                            } else {
                                addKey(tx);
                            }
                            return roundInTime();
                        });

        assertEquals(isLockedOut ? "LOCKED_OUT RUNNING" : "NEW PLANNED", before);
        assertEquals(List.of(before), user.texts(ClosingAccount.TASK));
        assertEquals(
                List.of(isLockedOut ? ClosingAccount.KEPT : "2 1 2"),
                user.texts(ClosingAccount.KEYS));
        assertFalse(account.hasEntry());
        assertEquals(isLate, lines.toString().contains("VaultBusyException"), "only late");
        round.run(user.sub);
        account.assertKeysAreGone();
    }

    @Test
    void aStopBeforeTheKeysIsMadeGood() throws Exception {
        account.askAndWait();

        assertThrows(Stopped.class, () -> round.run(user.sub, stopAtTheKeys()));
        account.assertNothingHappened("LOCKED_OUT RUNNING");

        round.run(user.sub);
        account.assertKeysAreGone();
        account.entry();
    }

    /** Without the entry, a restore would bring the account back. */
    @Test
    void aStopBetweenTheKeysAndTheEntryIsMadeGood() throws Exception {
        account.askAndWait();
        storage.deleted.before = DeletedAccountStopTest::stop;

        assertThrows(Stopped.class, () -> round.run(user.sub));
        account.assertKeysAreGone();
        assertFalse(account.hasEntry());

        storage.deleted.before = () -> {};
        round.run(user.sub);
        account.entry();
        account.assertKeysAreGone();
    }

    @Test
    void withoutS3TheKeysGoAndTheEntryComesLater() throws Exception {
        account.askAndWait();
        String vault = user.vault().id().value().toString();
        storage.deleted.fault = Optional.of(StoreFault.UNREACHABLE);

        List<JsonObject> lines = LogLines.of(() -> round.run(user.sub));

        account.assertKeysAreGone();
        assertFalse(account.hasEntry());
        JsonObject line =
                lines.stream()
                        .filter(found -> "deletion_run_failed".equals(found.getString("event")))
                        .findFirst()
                        .orElseThrow();
        assertEquals("unreachable", line.getString("failureCode"));
        String text = lines.toString();
        assertFalse(text.contains(user.sub) || text.contains(vault), "no ID of the person");
        assertTrue(FIELDS.containsAll(line.fieldNames()), line::toString);

        storage.deleted.fault = Optional.empty();
        round.run(user.sub);
        account.entry();
    }

    @Test
    void twoWorkersDoEachStepOnce() throws Exception {
        account.askAndWait();

        round.runTwice(user.sub);

        account.assertKeysAreGone();
        account.entry();
    }

    private static void stop() {
        throw new Stopped();
    }

    private static VaultClosing stopAtTheKeys() {
        return new VaultClosing(new VaultClosingDao()) {
            @Override
            public void deleteKeys(Tx tx, VaultRef vault) {
                super.deleteKeys(tx, vault);
                throw new Stopped();
            }
        };
    }

    private static void addKey(Tx tx) {
        VaultRef vault = new VaultDao().mine(tx).orElseThrow();
        DataKeyName name = new DataKeyName("vault", vault.id().value(), ContentPart.CONTENT, 99);
        new DataKeyDao().add(tx, vault, name, new byte[61]);
    }

    /** What the round writes to the log. It must end while the caller still holds the vault. */
    private List<JsonObject> roundInTime() {
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            return thread.submit(() -> LogLines.of(() -> round.run(user.sub)))
                    .get(SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("the round waits for the busy vault", e);
        }
    }

    /** The round waits for the open transaction of "work", and goes on after its end. */
    private void whileARoundWaits(Consumer<Tx> work) throws Exception {
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<?> running =
                    users.connection.asUser(
                            user.sub,
                            tx -> {
                                work.accept(tx);
                                Future<?> started = thread.submit(() -> round.run(user.sub));
                                RowLocks.untilOneWaits();
                                return started;
                            });
            running.get(1, TimeUnit.MINUTES);
        }
    }

    /** Both wait for the row of the task, one after the other. Gives their results. */
    private static List<Integer> bothWait(
            String sub, Callable<Integer> first, Callable<Integer> second) throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> running =
                    users.connection.asUser(
                            sub,
                            tx -> {
                                tx.list(
                                        "SELECT id FROM vault.deletion_task FOR UPDATE",
                                        Binder.NONE,
                                        row -> row.getString(1));
                                Future<Integer> one = threads.submit(first);
                                RowLocks.untilOneWaits();
                                Future<Integer> two = threads.submit(second);
                                RowLocks.untilSoManyWait(2);
                                return List.of(one, two);
                            });
            return List.of(
                    running.getFirst().get(1, TimeUnit.MINUTES),
                    running.getLast().get(1, TimeUnit.MINUTES));
        }
    }

    private static void change(Tx tx, String sql) {
        assertEquals(1, tx.update(sql, Binder.NONE), sql);
    }
}
