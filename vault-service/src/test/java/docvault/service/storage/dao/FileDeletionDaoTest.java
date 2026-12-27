package docvault.service.storage.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.document.TestUploads;
import docvault.service.document.TestUploads.Rows;
import docvault.service.storage.DueFile;
import docvault.service.storage.ObjectId;
import docvault.service.storage.ObjectName;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Which files a deletion takes, and that it never takes one of another vault. */
@Covers({"NFR-12", "NFR-55"})
class FileDeletionDaoTest {

    private static final FileDeletionDao DAO = new FileDeletionDao();
    private static final Duration HOUR = Duration.ofHours(1);

    private static final String LATER =
            "UPDATE vault.stored_object SET delete_after = now() + interval '35 days'";

    private final TestVaults users = new TestVaults();

    @AfterEach
    void close() {
        users.close();
    }

    @Test
    void onlyAFileOfThisUploadIsMarked() {
        String user = users.add();
        Rows rows = TestUploads.add(users, user, 1);
        TestUploads.add(users, user, 1);

        assertEquals(List.of(new ObjectId(rows.file())), mark(user, rows));

        assertEquals(List.of(due(rows)), dueFiles(user));
    }

    /** S3 could get the younger file after the deletion, and then no row would name it. */
    @Test
    void aWriteIsMarkedOnlyWhenItIsOld() {
        String user = users.add();
        Rows young = TestUploads.addUnfinished(users, user, 59);
        Rows old = TestUploads.addUnfinished(users, user, 61);

        assertEquals(List.of(), mark(user, young));
        assertEquals(List.of(new ObjectId(old.file())), mark(user, old));

        assertTrue(isLeft(user, young));
        assertEquals(List.of(due(old)), dueFiles(user));
    }

    /** A copy that waits for its day goes with its record, and never alone. */
    @Test
    void aFileForALaterDayStaysUntilItsRecordGoes() {
        String user = users.add();
        Rows rows = TestUploads.add(users, user, 1);
        mark(user, rows);
        users.asUser(user, tx -> tx.update(LATER, Binder.NONE));

        assertEquals(List.of(), dueFiles(user));
        assertTrue(isLeft(user, rows));

        mark(user, rows);
        assertEquals(List.of(due(rows)), dueFiles(user));
    }

    /** S3 can finish this file until its time comes. */
    @Test
    void aFailedWriteKeepsItsTimeWhenItsRecordGoes() {
        String user = users.add();
        Rows failed = TestUploads.addUnfinished(users, user, 0);
        ObjectId id = new ObjectId(failed.file());
        boolean isGivenUp = users.asWorker(tx -> new ObjectPurgeDao().giveUp(tx, id, HOUR));
        assertTrue(isGivenUp);

        assertEquals(List.of(id), mark(user, failed));

        assertEquals(List.of(), dueFiles(user));
        assertTrue(isLeft(user, failed));
    }

    /** The service asks S3 between the list and the deletion of the row. */
    @Test
    void aRowGoesOnlyWhenItIsMarkedAndHasThisName() {
        String user = users.add();
        Rows rows = TestUploads.add(users, user, 1);

        deleteRow(user, due(rows));
        assertEquals("1 1 4 1 0", TestUploads.counts(users, user));
        mark(user, rows);
        deleteRow(user, new DueFile(new ObjectId(rows.file()), ObjectName.random()));
        assertEquals("1 1 4 1 1", TestUploads.counts(users, user));
        deleteRow(user, due(rows));
        assertEquals("1 1 4 0 0", TestUploads.counts(users, user));
        assertFalse(isLeft(user, rows));
    }

    /** User B has the proof of the vault of A, or names the upload of A in the own vault. */
    @Test
    void noFileOfAnotherUserIsReached() {
        String a = users.add();
        String b = users.add();
        Rows rows = TestUploads.add(users, a, 1);
        VaultRef vaultOfA = users.load(a);

        assertEquals(List.of(), mark(b, rows));
        assertTrue(
                users.holds(
                        b,
                        vaultOfA,
                        (tx, vault) -> DAO.mark(tx, vault, rows.upload().value(), HOUR).isEmpty()));
        assertEquals("1 1 4 1 0", TestUploads.counts(users, a));

        mark(a, rows);
        deleteRow(b, due(rows));
        assertTrue(
                users.holds(
                        b,
                        vaultOfA,
                        (tx, vault) -> {
                            DAO.deleteRows(tx, vault, List.of(due(rows)));
                            return DAO.due(tx, vault, 10).isEmpty()
                                    && !DAO.isLeft(tx, vault, rows.upload().value());
                        }));
        assertEquals("1 1 4 1 1", TestUploads.counts(users, a));
    }

    private static DueFile due(Rows rows) {
        return new DueFile(new ObjectId(rows.file()), rows.name());
    }

    private List<ObjectId> mark(String user, Rows rows) {
        return users.with(user, (tx, vault) -> DAO.mark(tx, vault, rows.upload().value(), HOUR));
    }

    private List<DueFile> dueFiles(String user) {
        return users.with(user, (tx, vault) -> DAO.due(tx, vault, 10));
    }

    private boolean isLeft(String user, Rows rows) {
        return users.holds(user, (tx, vault) -> DAO.isLeft(tx, vault, rows.upload().value()));
    }

    private void deleteRow(String user, DueFile file) {
        users.with(
                user,
                (tx, vault) -> {
                    DAO.deleteRows(tx, vault, List.of(file));
                    return file;
                });
    }
}
