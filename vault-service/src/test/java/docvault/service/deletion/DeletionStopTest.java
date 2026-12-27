package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.document.TestUploads.Rows;
import docvault.service.storage.FileDeletion;
import docvault.service.storage.dao.FileDeletionDao;
import docvault.service.vault.dao.VaultRef;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** A stop between two steps, and two instances at the same time (docs/spec/02, section 14.1). */
@Covers({"FR-10", "NFR-54", "NFR-55"})
class DeletionStopTest {

    /** Where the work ends. */
    enum Stop {
        IN_ROWS,
        BEFORE_LIST,
        AFTER_LIST,
        BEFORE_FILE,
        AFTER_FILE,
        AFTER_FILE_ROW
    }

    /**
     * No code of the service catches it, and none has a "finally" that writes. So what is left is
     * the same as after the end of the process.
     */
    private static final class Stopped extends Error {
        private static final long serialVersionUID = 1;
    }

    private static final String STATE =
            "SELECT state FROM vault.stored_object WHERE object_name = ?";

    private final TestDeletions test = new TestDeletions();

    @AfterEach
    void close() {
        test.close();
    }

    @ParameterizedTest
    @CsvSource({
        "IN_ROWS, NEW PLANNED, 1 2 6 1 0, true, 0",
        "BEFORE_LIST, ROWS RUNNING, 0 0 0 1 1, true, 0",
        "AFTER_LIST, ROWS RUNNING, 0 0 0 1 1, true, 1",
        "BEFORE_FILE, LISTED RUNNING, 0 0 0 1 1, true, 1",
        "AFTER_FILE, LISTED RUNNING, 0 0 0 1 1, false, 1",
        "AFTER_FILE_ROW, LISTED RUNNING, 0 0 0 0 0, false, 1"
    })
    void aRestartFinishesTheWork(
            Stop stop, String state, String counts, boolean isInStorage, int entries) {
        String user = test.users.add();
        Rows upload = test.upload(user, 2);
        test.plan(user, DeletionTarget.UPLOAD, upload.upload().value());

        DeletionRun stopping = runUntil(stop);
        assertThrows(Stopped.class, stopping::round);

        assertEquals(List.of(state), test.states(user));
        assertEquals(counts, test.counts(user));
        assertEquals(isInStorage, test.store.files.containsKey(upload.name()));
        assertEquals(entries, test.list.entries.size());

        clearHooks();
        test.run().round();

        assertEquals(List.of("LISTED DONE"), test.states(user));
        assertEquals("0 0 0 0 0", test.counts(user));
        assertTrue(test.store.files.isEmpty());
        assertEquals(1, test.list.entries.size());
    }

    /**
     * Else UnknownFiles could find an empty bucket and a complete file in the database, when a user
     * deletes the last document (docs/spec/02, section 12.3).
     */
    @Test
    void noRowIsStoredWhenItsFileGoes() {
        String user = test.users.add();
        Rows upload = test.upload(user, 1);
        test.plan(user, DeletionTarget.UPLOAD, upload.upload().value());
        List<String> states = new ArrayList<>();
        test.store.beforeDelete =
                name ->
                        states.addAll(
                                test.users.asWorker(tx ->
                                        tx.list(
                                                STATE,
                                                statement -> statement.setObject(1, name.value()),
                                                row -> row.getString(1))));

        test.run().round();

        assertEquals(List.of("DELETE_PENDING"), states);
        assertTrue(test.store.files.isEmpty());
    }

    /** From the version before, or from a feature that has no files: only the entry is left. */
    @ParameterizedTest
    @EnumSource(names = {"UPLOAD", "DOCUMENT"})
    void aTaskThatWaitsOnlyForItsEntryEnds(DeletionTarget target) {
        String user = test.users.add();
        test.plan(user, target, UUID.randomUUID());
        test.users.asUser(
                user,
                tx ->
                        tx.update(
                                "UPDATE vault.deletion_task SET step = 'OBJECTS', state ="
                                        + " 'RUNNING'",
                                Binder.NONE));

        test.run().round();

        assertEquals(List.of("LISTED DONE"), test.states(user));
        assertEquals(1, test.list.entries.size());
    }

    /** The lock of the instance can move while the old one still works. */
    @Test
    void twoInstancesDoTheSameTaskOnce() throws Exception {
        String user = test.users.add();
        Rows upload = test.upload(user, 1);
        UUID target = upload.upload().value();
        test.plan(user, DeletionTarget.UPLOAD, target);
        test.users.with(
                user,
                (tx, vault) -> {
                    test.rows.delete(tx, vault, upload.upload());
                    test.deletions.rowsGo(tx, vault, DeletionTarget.UPLOAD, target);
                    return "";
                });
        CyclicBarrier both = new CyclicBarrier(2);
        test.store.beforeDelete = name -> meet(both);

        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            Future<?> one = threads.submit(() -> test.run().round());
            Future<?> two = threads.submit(() -> test.run().round());
            one.get(1, TimeUnit.MINUTES);
            two.get(1, TimeUnit.MINUTES);
        }

        assertEquals("0 0 0 0 0", test.counts(user));
        assertTrue(test.store.files.isEmpty());
        assertEquals(1, test.list.entries.size());
        assertEquals(1, test.states(user).stream().filter("LISTED DONE"::equals).count());
    }

    /** Both saw the task before one of them started it. */
    @Test
    void theRowsGoOnlyOnce() {
        String user = test.users.add();
        Rows upload = test.upload(user, 1);
        test.plan(user, DeletionTarget.UPLOAD, upload.upload().value());
        DeletionTask seen = onlyTask(user);
        test.run().round();
        Rows newer = test.upload(user, 1);

        test.steps(test.rows, test.files, test.store, test.list).run(seen);

        assertTrue(test.store.files.containsKey(newer.name()));
        assertEquals(1, test.list.entries.size());
        assertEquals("1 1 4 1 0", test.counts(user));
    }

    /** The end of an upload cancels the task after somebody has read it. */
    @Test
    void aTaskThatWasCancelledInTheMeantimeDeletesNothing() {
        String user = test.users.add();
        Rows upload = test.upload(user, 1);
        test.plan(user, DeletionTarget.UPLOAD, upload.upload().value());
        DeletionTask seen = onlyTask(user);
        assertTrue(test.cancel(user, DeletionTarget.UPLOAD, upload.upload().value()));

        test.steps(test.rows, test.files, test.store, test.list).run(seen);

        assertEquals("1 1 4 1 0", test.counts(user));
        assertEquals(1, test.store.files.size());
        assertTrue(test.list.entries.isEmpty());
    }

    private DeletionTask onlyTask(String user) {
        List<DeletionTask> found = test.tasks(user);
        assertEquals(1, found.size());
        return found.getFirst();
    }

    private DeletionRun runUntil(Stop stop) {
        test.store.beforeDelete = name -> stopAt(stop, Stop.BEFORE_FILE);
        test.store.afterDelete = name -> stopAt(stop, Stop.AFTER_FILE);
        test.list.before = () -> stopAt(stop, Stop.BEFORE_LIST);
        test.list.after = () -> stopAt(stop, Stop.AFTER_LIST);
        FileDeletion files =
                new FileDeletion(new FileDeletionDao()) {
                    @Override
                    public boolean isLeft(Tx tx, VaultRef vault, UUID upload) {
                        stopAt(stop, Stop.AFTER_FILE_ROW);
                        return super.isLeft(tx, vault, upload);
                    }
                };
        return test.run(test.rows(() -> stopAt(stop, Stop.IN_ROWS)), files, test.store, test.list);
    }

    private void clearHooks() {
        test.store.beforeDelete = name -> {};
        test.store.afterDelete = name -> {};
        test.list.before = () -> {};
        test.list.after = () -> {};
    }

    private static void stopAt(Stop chosen, Stop here) {
        if (chosen == here) {
            throw new Stopped();
        }
    }

    private static void meet(CyclicBarrier both) {
        try {
            both.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (BrokenBarrierException | TimeoutException e) {
            throw new IllegalStateException("The other instance did not come", e);
        }
    }
}
