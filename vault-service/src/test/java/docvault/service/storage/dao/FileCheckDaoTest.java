package docvault.service.storage.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.document.TestUploads;
import docvault.service.document.TestUploads.Rows;
import docvault.service.storage.ObjectId;
import docvault.service.storage.ObjectName;
import docvault.service.vault.dao.TestVaults;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The worker role finds the rows of all vaults. A row that it misses would look like garbage. */
@Covers("NFR-55")
class FileCheckDaoTest {

    private static final FileCheckDao DAO = new FileCheckDao();

    private final TestVaults users = new TestVaults();

    @AfterEach
    void close() {
        users.close();
    }

    @Test
    void aRowInAnyStateAndAnyVaultIsFound() {
        Rows stored = TestUploads.add(users, users.add(), 1);
        String other = users.add();
        Rows written = TestUploads.addUnfinished(users, other, 0);
        Rows givenUp = TestUploads.addUnfinished(users, other, 0);
        users.asWorker(tx ->
                new ObjectPurgeDao()
                        .giveUp(tx, new ObjectId(givenUp.file()), Duration.ofMinutes(30)));
        Set<ObjectName> all = Set.of(stored.name(), written.name(), givenUp.name());

        List<ObjectName> asked =
                List.of(stored.name(), ObjectName.random(), written.name(), givenUp.name());

        assertEquals(all, users.asWorker(tx -> DAO.known(tx, asked)));
        assertEquals(Set.of(), users.asWorker(tx -> DAO.known(tx, List.of())));
        assertTrue(users.asWorker(DAO::hasStored));
    }
}
