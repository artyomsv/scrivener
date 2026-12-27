package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.RowLocks;
import docvault.service.db.Tx;
import docvault.service.document.TestUploads;
import docvault.service.document.TestUploads.Rows;
import docvault.service.log.LogLines;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.TestVaults.VaultWork;
import io.vertx.core.json.JsonObject;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A deletion against a transaction that holds the vault and many of its data keys, as a key change
 * does (docs/spec/02, rule R4). With another order the two could wait for each other.
 */
@Covers("NFR-55")
class BusyVaultTest {

    private static final String VAULT = "SELECT id::text FROM vault.vault FOR NO KEY UPDATE";

    /** The deletion takes the key of the file last, so without the vault it stops there. */
    private static final String KEY_OF_THE_FILE =
            "SELECT id::text FROM vault.data_key WHERE record_type = 'stored_object' FOR UPDATE";

    private static final String ALL_KEYS = "SELECT id::text FROM vault.data_key FOR UPDATE NOWAIT";

    private static final String UPLOAD = "SELECT id::text FROM vault.upload FOR UPDATE NOWAIT";

    /** As the wait of a plan: its time came longer ago than the 24 hours of the alarm. */
    private static final Duration LATE = Duration.ofHours(-25);

    /** Shorter than the lock limit of the role. */
    private static final long SECONDS = 4;

    private final TestDeletions test = new TestDeletions();
    private final ExecutorService thread = Executors.newSingleThreadExecutor();

    /** What the round with the busy vault wrote to the log. */
    private List<JsonObject> lines = List.of();

    @AfterEach
    void close() {
        thread.close();
        test.close();
    }

    @Test
    void aPlannedDeletionComesAgainAndDoesNotHoldTheOthers() throws Exception {
        String busy = test.users.add();
        String free = test.users.add();
        for (String user : List.of(busy, free)) {
            Rows upload = test.upload(user, 1);
            test.plan(user, DeletionTarget.UPLOAD, upload.upload().value());
        }
        test.visitFirst(busy);

        assertEquals(List.of("NEW PLANNED", "LISTED DONE"), roundWhileBusy(busy, free));
        assertEquals("1 1 4 1 0", test.counts(busy));
        assertEquals(List.of(), lines);

        test.run().round();
        assertEquals(List.of("LISTED DONE"), test.states(busy));
        assertEquals("0 0 0 0 0", test.counts(busy));
    }

    /** Without the line nobody would see that the deletion never comes. */
    @Test
    void aLateDeletionInABusyVaultIsInTheLog() throws Exception {
        String busy = test.users.add();
        String free = test.users.add();
        for (String user : List.of(busy, free)) {
            UUID upload = test.upload(user, 1).upload().value();
            test.plan(user, DeletionTarget.UPLOAD, upload, LATE);
        }
        test.visitFirst(busy);

        assertEquals(List.of("NEW PLANNED", "LISTED DONE"), roundWhileBusy(busy, free));

        assertOneLine();
    }

    /** The rows are gone, and an old write is left. Only a late task writes a line. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void theMarkOfAnOldWriteWaitsForTheNextRound(boolean isLate) throws Exception {
        String user = test.users.add();
        Rows upload = TestUploads.addUnfinished(test.users, user, 0);
        UUID id = upload.upload().value();
        test.plan(user, DeletionTarget.UPLOAD, id, isLate ? LATE : Duration.ZERO);
        assertEquals(List.of(), LogLines.of(() -> test.run().round()));
        assertEquals("0 0 0 1 0", test.counts(user));
        TestPurge.passMinutes(id, 120);

        assertEquals(List.of("LISTED RUNNING"), roundWhileBusy(user));
        assertEquals("0 0 0 1 0", test.counts(user));
        if (isLate) {
            assertOneLine();
        } else {
            assertEquals(List.of(), lines);
        }

        test.run().round();
        assertEquals(List.of("LISTED DONE"), test.states(user));
        assertEquals("0 0 0 0 0", test.counts(user));
    }

    /**
     * It waits before it holds a data key. Else the database stops one of the two. A new epoch does
     * not mean that the vault is gone.
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void theDeletionOfAUserWaitsForTheVault(boolean hasNewKey) throws Exception {
        String user = test.users.add();
        Rows upload = test.upload(user, 1);

        assertWaits(
                user,
                hasNewKey,
                (tx, vault) -> {
                    test.rows.delete(tx, vault, upload.upload());
                    return true;
                });
    }

    /** The document takes its upload along. It must not hold the upload before the vault. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void theDeletionOfTheLastDocumentWaitsForTheVault(boolean hasNewKey) throws Exception {
        String user = test.users.add();
        Rows upload = test.upload(user, 1);

        assertWaits(
                user,
                hasNewKey,
                (tx, vault) -> {
                    test.rows.delete(tx, vault, upload.documents().getFirst());
                    return true;
                });
    }

    /** While it waits, the other transaction gets each key and the upload. Then all goes. */
    private void assertWaits(String user, boolean hasNewKey, VaultWork<Boolean> deletion)
            throws Exception {
        Future<?> waiting =
                test.users.asUser(
                        user,
                        tx -> {
                            lock(tx, VAULT);
                            lock(tx, KEY_OF_THE_FILE);
                            Future<?> started =
                                    thread.submit(() -> test.users.with(user, deletion));
                            RowLocks.untilOneWaits();
                            assertEquals(4, lock(tx, ALL_KEYS));
                            assertEquals(1, lock(tx, UPLOAD));
                            if (hasNewKey) {
                                TestVaults.raiseEpoch(tx);
                            }
                            return started;
                        });
        waiting.get(SECONDS, TimeUnit.SECONDS);

        assertEquals("0 0 0 1 1", test.counts(user));
    }

    /** Runbook R05 names the event and the class. */
    private void assertOneLine() {
        assertEquals(1, lines.size());
        JsonObject line = lines.getFirst();
        assertEquals("deletion_run_failed", line.getString("event"));
        assertEquals("docvault.service.deletion.VaultBusyException", line.getString("errorClass"));
        assertEquals(1, line.getInteger("count"));
    }

    /** Gives the tasks of these users after the round, while the first one is still busy. */
    private List<String> roundWhileBusy(String... users) {
        return test.users.asUser(
                users[0],
                tx -> {
                    lock(tx, VAULT);
                    return inTime(() -> {
                        lines = LogLines.of(() -> test.run().round());
                        return List.of(users).stream()
                                .flatMap(user -> test.states(user).stream())
                                .toList();
                    });
                });
    }

    private <T> T inTime(Callable<T> work) {
        try {
            return thread.submit(work).get(SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("the round waits for the busy vault", e);
        }
    }

    private static int lock(Tx tx, String sql) {
        return tx.list(sql, Binder.NONE, row -> row.getString(1)).size();
    }
}
