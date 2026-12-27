package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.OneConnection;
import docvault.service.db.OwnDatabase;
import docvault.service.storage.dao.FileCheckDao;
import docvault.service.storage.dao.InstallationDao;
import docvault.service.storage.dao.UnknownObjectDao;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** With a database of its own, because a count forgets the names of other tests. */
@Covers("NFR-55")
class GarbageRowsTest {

    /** UnknownFilesWaitTest has the same rule with rows in memory. */
    @Test
    void afterAGapNoTimeIsRemembered() throws Exception {
        ObjectName name = ObjectName.random();
        try (OwnDatabase database = new OwnDatabase();
                OneConnection connection = new OneConnection(database.pools(), 2)) {
            GarbageRows rows =
                    new GarbageRows.InDatabase(
                            connection.of(() -> ""),
                            new FileCheckDao(),
                            new InstallationDao(),
                            new UnknownObjectDao());
            rows.setCounted(1, List.of(), List.of(name));

            assertEquals(Set.of(name), rows.remembered(UnknownFiles.COUNT_GAP).keySet());
            assertEquals(Map.of(), rows.remembered(Duration.ZERO));
        }
    }
}
