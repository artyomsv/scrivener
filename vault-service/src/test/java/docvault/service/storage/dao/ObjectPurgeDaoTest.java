package docvault.service.storage.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.document.TestUploads;
import docvault.service.document.TestUploads.Rows;
import docvault.service.storage.DueFile;
import docvault.service.storage.ObjectId;
import docvault.service.storage.ObjectName;
import docvault.service.vault.dao.TestVaults;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The statement that deletes a row looks at the row again, because S3 worked in the meantime. */
@Covers("NFR-55")
class ObjectPurgeDaoTest {

    private static final ObjectPurgeDao DAO = new ObjectPurgeDao();

    private final TestVaults users = new TestVaults();

    @AfterEach
    void close() {
        users.close();
    }

    @Test
    void onlyAMarkedRowWithThisNameAndAtItsTimeGoes() {
        String user = users.add();
        Rows rows = TestUploads.add(users, user, 1);
        DueFile file = new DueFile(new ObjectId(rows.file()), rows.name());

        assertFalse(delete(file));
        mark(user, "now() + interval '1 minute'");
        assertFalse(delete(file));
        assertFalse(isDue(file));
        mark(user, "now()");
        assertTrue(isDue(file));
        assertFalse(delete(new DueFile(file.id(), ObjectName.random())));
        assertEquals("1 1 4 1 1", TestUploads.counts(users, user));

        assertTrue(delete(file));
        assertFalse(delete(file));
        assertEquals("1 1 4 0 0", TestUploads.counts(users, user));
    }

    private boolean delete(DueFile file) {
        return users.asWorker(tx -> DAO.delete(tx, file));
    }

    private boolean isDue(DueFile file) {
        return users.asWorker(tx -> DAO.due(tx, Optional.empty(), 1_000).contains(file));
    }

    private void mark(String user, String time) {
        users.asUser(
                user,
                tx ->
                        tx.update(
                                "UPDATE vault.stored_object SET state = 'DELETE_PENDING',"
                                        + " delete_after = "
                                        + time,
                                statement -> {}));
    }
}
