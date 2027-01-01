package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.deletion.TestAccounts.File;
import docvault.service.deletion.TestAccounts.Kind;
import docvault.service.deletion.dao.AccountStepDao;
import docvault.service.vault.VaultClosing;
import docvault.service.vault.dao.VaultClosingDao;
import docvault.service.vault.dao.VaultRef;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A stop, a second run and other work during the steps OBJECTS and ROWS of a deleted account. */
@Covers({"FR-16", "NFR-55"})
class AccountDataStopTest {

    /** No code of the service catches it, so what is left is the same as after the end. */
    private static final class Stopped extends Error {
        private static final long serialVersionUID = 1;
    }

    private static final Kind STORED = new Kind("UPLOAD_FILE", "upload", "STORED", true, null);

    /** Two questions, the marks, the row of the file, the step OBJECTS and the step ROWS. */
    private static final int COMMITS = 6;

    /** Shorter than the lock limit of the role. */
    private static final long SECONDS = 4;

    private final TestAccounts accounts = new TestAccounts();
    private final String user = accounts.users.add();

    @AfterEach
    void close() {
        accounts.close();
    }

    /** The process ends directly after a commit, each time one commit later. */
    @Test
    void aStopAfterEachCommitLosesNothing() {
        int commits = 0;
        boolean isStopped = true;
        while (isStopped) {
            commits++;
            String stopped = accounts.users.add();
            File file = accounts.addFile(stopped, STORED);
            accounts.start(stopped, "KEYS", "RUNNING");
            DeletionTask task = accounts.task(stopped);
            stopAfterCommit(commits);
            isStopped = isStopped(() -> accounts.steps(new AccountStepDao()).run(task));
            // The questions of this test are commits too.
            accounts.connections.afterNextCommit(() -> {});
            if (isStopped) {
                assertNothingIsLost(stopped, file, "after commit " + commits);
                accounts.run(stopped);
            }
            assertDone(stopped);
        }
        assertEquals(COMMITS, commits - 1);
    }

    private void stopAfterCommit(int number) {
        accounts.connections.afterNextCommit(() -> {
            if (number == 1) {
                throw new Stopped();
            }
            stopAfterCommit(number - 1);
        });
    }

    private static boolean isStopped(Runnable run) {
        try {
            run.run();
            return false;
        } catch (Stopped _) {
            return true;
        }
    }

    /** A file without a row is never found again. A file goes only after the entry. */
    private void assertNothingIsLost(String stopped, File file, String moment) {
        boolean isInStorage = accounts.store.files.containsKey(file.name());
        assertTrue(!isInStorage || accounts.vaultsAndFiles(stopped).getLast() == 1, moment);
        UUID task = accounts.task(stopped).id();
        assertTrue(isInStorage || accounts.deletions.list.entries.containsKey(task), moment);
    }

    /** S3 has deleted the file, and the process ends before its row goes. */
    @Test
    void aStopAfterTheAnswerOfS3IsMadeGood() {
        accounts.addFile(user, STORED);
        accounts.start(user, "KEYS", "RUNNING");
        accounts.store.afterDelete = _ -> stop();

        assertTrue(isStopped(() -> accounts.run(user)));

        assertEquals(List.of("KEYS RUNNING"), accounts.deletions.states(user));
        assertEquals(List.of(1, 1), accounts.vaultsAndFiles(user));
        accounts.store.afterDelete = _ -> {};
        accounts.run(user);
        assertDone(user);
    }

    /** Half of the last step would leave rows that no task knows. */
    @Test
    void aStopInsideTheStepRowsTakesAllOfItBack() {
        accounts.start(user, "KEYS", "RUNNING");

        assertTrue(isStopped(() -> run(whenTheVaultGoes(AccountDataStopTest::stop))));

        assertEquals(List.of("OBJECTS RUNNING"), accounts.deletions.states(user));
        assertEquals(List.of(1, 0), accounts.vaultsAndFiles(user));
        accounts.run(user);
        assertDone(user);
    }

    /** Two workers have read the same task. */
    @Test
    void aSecondRunWithTheSameTaskFindsNothingToDo() {
        accounts.addFile(user, STORED);
        accounts.start(user, "KEYS", "RUNNING");
        DeletionTask task = accounts.task(user);

        accounts.steps(new AccountStepDao()).run(task);
        accounts.steps(new AccountStepDao()).run(task);

        assertDone(user);
        assertEquals(List.of(user), accounts.lostFeeds);
    }

    /** The second run does all of the work while the first one waits for S3. */
    @Test
    void aSecondRunDuringTheDeletionOfAFileIsNoFault() {
        accounts.addFile(user, STORED);
        accounts.addFile(user, STORED);
        accounts.start(user, "KEYS", "RUNNING");
        accounts.store.beforeDelete =
                _ -> {
                    accounts.store.beforeDelete = _ -> {};
                    runInTime();
                    assertDone(user);
                };

        accounts.run(user);

        assertDone(user);
        assertEquals(List.of(user), accounts.lostFeeds);
    }

    /** The vault goes in the first run, and its transaction is not at its end. */
    @Test
    void aSecondRunDuringTheStepRowsDoesNothing() {
        accounts.start(user, "KEYS", "RUNNING");

        run(whenTheVaultGoes(this::runInTime));

        assertDone(user);
        assertEquals(List.of(user), accounts.lostFeeds);
    }

    /** The deletions of other users come after it, so it does not wait. */
    @ParameterizedTest
    @ValueSource(strings = {"KEYS", "OBJECTS"})
    void aBusyVaultStaysForTheNextRound(String step) {
        accounts.addFile(user, STORED);
        accounts.start(user, step, "RUNNING");

        accounts.users.asUser(
                user,
                tx -> {
                    tx.list(
                            "SELECT id::text FROM vault.vault FOR NO KEY UPDATE",
                            Binder.NONE,
                            row -> row.getString(1));
                    runInTime();
                    return true;
                });

        assertEquals(List.of(step + " RUNNING"), accounts.deletions.states(user));
        assertEquals(List.of(1, 1), accounts.vaultsAndFiles(user));
        accounts.run(user);
        assertDone(user);
    }

    private void run(VaultClosing closing) {
        AccountSteps steps =
                accounts.steps(
                        new AccountStepDao(), closing, accounts.store, accounts.deletions.list);
        steps.run(accounts.task(user));
    }

    /** Does this in the step ROWS, before its transaction ends. */
    private static VaultClosing whenTheVaultGoes(Runnable then) {
        return new VaultClosing(new VaultClosingDao()) {
            @Override
            public void delete(Tx tx, VaultRef vault) {
                super.delete(tx, vault);
                then.run();
            }
        };
    }

    private static void stop() {
        throw new Stopped();
    }

    private void assertDone(String sub) {
        assertEquals(List.of("ROWS RUNNING"), accounts.deletions.states(sub));
        assertEquals(List.of(0, 0), accounts.vaultsAndFiles(sub));
        assertEquals(Set.of(), accounts.store.files.keySet());
    }

    private void runInTime() {
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            thread.submit(() -> accounts.run(user)).get(SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("the second run does not stay out of the way", e);
        }
    }
}
