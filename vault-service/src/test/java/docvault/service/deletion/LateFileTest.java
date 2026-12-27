package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.document.TestUploads;
import docvault.service.document.TestUploads.Rows;
import docvault.service.storage.ObjectId;
import docvault.service.storage.ObjectStore;
import docvault.service.storage.dao.ObjectPurgeDao;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * A user deletes an upload directly after a failed write, and S3 finishes the file only then
 * (docs/spec/02, section 14.1). The numbers are the ones of DeletionStepsTest.
 */
@Covers("NFR-55")
class LateFileTest {

    private static final String NOTHING = "0 0 0 0 0";

    private final OneConnection connections = new OneConnection(4);
    private final TestDeletions test = new TestDeletions(connections);
    private final String user = test.users.add();

    @AfterEach
    void close() {
        test.close();
    }

    @Test
    void theFileAndItsRowAreGoneAfterTheWait() {
        deleteAfterAFailedWrite();

        test.run().round();
        assertEquals(NOTHING, test.counts(user));
        assertTrue(test.store.files.isEmpty());
        assertEquals(List.of("LISTED DONE"), test.states(user));
    }

    /** ObjectPurge looks for failed writes each minute too, so it can be the first one. */
    @Test
    void theTaskEndsWhenThePurgeWasFaster() {
        ObjectPurge purge =
                TestPurge.purge(connections.of(() -> ""), test.store, test.list, () -> true);
        purge.step(); // the daily round
        deleteAfterAFailedWrite();

        purge.step();
        assertEquals(NOTHING, test.counts(user));
        assertTrue(test.store.files.isEmpty());
        assertEquals(List.of("LISTED RUNNING"), test.states(user));

        test.run().round();
        assertEquals(List.of("LISTED DONE"), test.states(user));
        assertEquals(1, test.list.entries.size());
    }

    /** An old copy of "lost or stolen" was complete, so nothing can come late. */
    @Test
    void anOldCopyDoesNotMakeTheDeletionWait() {
        Rows upload = test.upload(user, 1);
        test.users.with(
                user,
                (tx, vault) -> {
                    test.rows.deleteFiles(tx, vault, upload.upload());
                    return tx.update(
                            "UPDATE vault.stored_object SET delete_after = now() + interval '35"
                                    + " days'",
                            Binder.NONE);
                });
        delete(upload);

        test.run().round();

        assertEquals(NOTHING, test.counts(user));
        assertTrue(test.store.files.isEmpty());
        assertEquals(List.of("LISTED DONE"), test.states(user));
    }

    /** At the end the file is there, and its wait is over. */
    private void deleteAfterAFailedWrite() {
        Rows upload = TestUploads.addUnfinished(test.users, user, 0);
        ObjectId file = new ObjectId(upload.file());
        boolean isGivenUp =
                test.users.asWorker(
                        tx -> new ObjectPurgeDao().giveUp(tx, file, ObjectStore.LONGEST_WRITE));
        assertTrue(isGivenUp);
        delete(upload);

        test.run().round();
        assertEquals("0 0 0 1 0", test.counts(user));
        assertEquals(List.of("LISTED RUNNING"), test.states(user));
        assertEquals(1, test.list.entries.size());
        test.store.files.put(upload.name(), new byte[1]);
        TestPurge.passMinutes(
                upload.upload().value(), (int) ObjectStore.LONGEST_WRITE.toMinutes() + 1);
    }

    /** What the user asks for: the keys and the rows go at once. */
    private void delete(Rows upload) {
        test.users.with(
                user,
                (tx, vault) -> {
                    test.rows.delete(tx, vault, upload.upload());
                    test.deletions.rowsGo(
                            tx, vault, DeletionTarget.UPLOAD, upload.upload().value());
                    return upload;
                });
    }
}
