package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.AllRows;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** A stop and a second run during the steps LOGIN and LISTED of a deleted account. */
@Covers({"FR-16", "NFR-55"})
class AccountEndStopTest {

    /** No code of the service catches it, so what is left is the same as after the end. */
    private static final class Stopped extends Error {
        private static final long serialVersionUID = 1;
    }

    /**
     * For LOGIN: two questions, the task again, the user. For LISTED: two questions, the task. The
     * wait between the two asks nothing.
     */
    private static final int COMMITS = 7;

    /** Shorter than the lock limit of the role. */
    private static final long SECONDS = 4;

    private final TestAccounts accounts = new TestAccounts();
    private final TestAccountEnd end = new TestAccountEnd(accounts);
    private final String user = accounts.users.add();

    @AfterEach
    void close() {
        accounts.close();
    }

    /** The process ends directly after a commit, each time one commit later. */
    @Test
    void aStopAfterEachCommitLosesNothing() throws Exception {
        int commits = 0;
        boolean isStopped = true;
        while (isStopped) {
            commits++;
            String stopped = accounts.users.add();
            String logId = end.logIdOf(stopped);
            DeletionTask task = end.atRows(stopped);
            stopAfterCommit(commits);
            isStopped = isStopped(() -> runAll(task));
            // The questions of this test are commits too.
            accounts.connections.afterNextCommit(() -> {});
            if (isStopped) {
                String moment = "after commit " + commits;
                assertEquals(end.hasUser(stopped), AllRows.actionsOf(logId).isEmpty(), moment);
                assertTrue(accounts.deletions.list.entries.containsKey(task.id()), moment);
                end.restart();
                runAll(task);
            }
            assertDone(stopped, logId, task);
        }
        assertEquals(COMMITS, commits - 1);
    }

    /** Both steps, as the rounds of some minutes do them. */
    private void runAll(DeletionTask atRows) {
        end.steps().run(atRows);
        DeletionTask atLogin = TestAccountEnd.atLogin(atRows);
        end.steps().run(atLogin);
        end.letTheTokensEnd();
        end.steps().run(atLogin);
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

    /** Keycloak has deleted the login, and the process ends before the user goes. */
    @Test
    void aStopAfterTheAnswerOfKeycloakIsMadeGood() throws Exception {
        String logId = end.logIdOf(user);
        DeletionTask task = end.atRows(user);
        end.atKeycloak =
                _ -> {
                    throw new Stopped();
                };

        assertTrue(isStopped(() -> end.run(user)));

        assertEquals(List.of("ROWS RUNNING"), accounts.deletions.states(user));
        assertTrue(end.hasUser(user));
        end.atKeycloak = _ -> {};
        end.restart();
        runAll(task);
        assertEquals(List.of(user, user), end.asked, "a login that is gone already is no fault");
        assertDone(user, logId, task);
    }

    /** The second worker does all of the step while the first one waits for Keycloak. */
    @Test
    void aSecondRunDuringTheCallWritesNoSecondLine() throws Exception {
        String logId = end.logIdOf(user);
        DeletionTask task = end.atRows(user);
        end.atKeycloak =
                _ -> {
                    end.atKeycloak = _ -> {};
                    inTime(() -> end.steps().run(task));
                    assertFalse(end.hasUser(user));
                };

        end.steps().run(task);

        assertEquals(List.of(user, user), end.asked);
        assertEquals(List.of("ACCOUNT_DELETED"), AllRows.actionsOf(logId));
        runAll(task);
        assertDone(user, logId, task);
    }

    /** It reads the task again directly before the call. */
    @Test
    void aRunWithAnOldTaskDoesNotAskKeycloakAgain() throws Exception {
        String logId = end.logIdOf(user);
        DeletionTask task = end.atRows(user);

        end.steps().run(task);
        end.steps().run(task);

        assertEquals(List.of(user), end.asked);
        assertEquals(List.of("ACCOUNT_DELETED"), AllRows.actionsOf(logId));
        runAll(task);
        runAll(task);
        assertEquals(List.of(user), end.asked);
        assertDone(user, logId, task);
    }

    @Test
    void aSecondRunDuringTheLastStepIsNoFault() throws Exception {
        String logId = end.logIdOf(user);
        DeletionTask task = end.atRows(user);
        end.steps().run(task);
        DeletionTask atLogin = TestAccountEnd.atLogin(task);
        end.steps().run(atLogin);
        end.letTheTokensEnd();
        accounts.deletions.list.after =
                () -> {
                    accounts.deletions.list.after = () -> {};
                    inTime(() -> end.steps().run(atLogin));
                    assertEquals(List.of(), accounts.deletions.states(user));
                };

        end.steps().run(atLogin);

        assertDone(user, logId, task);
    }

    private void assertDone(String sub, String logId, DeletionTask task) throws Exception {
        assertEquals(List.of(), accounts.deletions.states(sub));
        assertFalse(end.hasUser(sub));
        assertEquals(List.of("ACCOUNT_DELETED"), AllRows.actionsOf(logId));
        assertTrue(accounts.deletions.list.entries.containsKey(task.id()));
    }

    private static void inTime(Runnable run) {
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            thread.submit(run).get(SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (Exception e) {
            throw new IllegalStateException("the second run does not stay out of the way", e);
        }
    }
}
