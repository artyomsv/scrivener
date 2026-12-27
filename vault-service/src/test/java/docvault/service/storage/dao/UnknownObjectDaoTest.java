package docvault.service.storage.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.OneConnection;
import docvault.service.db.OwnDatabase;
import docvault.service.db.Tx;
import docvault.service.storage.ObjectName;
import docvault.service.vault.dao.TestVaults;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** With a database of its own, because each full count forgets the names of others. */
@Covers("NFR-55")
class UnknownObjectDaoTest {

    private final UnknownObjectDao dao = new UnknownObjectDao();

    @Test
    void anOldTimeStaysAndANameThatIsNotFoundGoes() throws Exception {
        ObjectName stays = ObjectName.random();
        ObjectName goes = ObjectName.random();
        ObjectName comes = ObjectName.random();
        try (OwnDatabase database = new OwnDatabase();
                TestVaults vaults = new TestVaults(new OneConnection(database.pools(), 2))) {
            assertEquals(Map.of(), change(vaults, List.of(), List.of()));
            Map<ObjectName, Instant> first = change(vaults, List.of(), List.of(stays, goes));
            assertEquals(Set.of(stays, goes), first.keySet());

            Map<ObjectName, Instant> second = change(vaults, List.of(stays), List.of(stays, comes));
            assertEquals(Set.of(stays, comes), second.keySet());
            assertEquals(first.get(stays), second.get(stays));
            assertTrue(second.get(comes).isAfter(first.get(stays)));

            // As after a gap: the times start again.
            Map<ObjectName, Instant> third = change(vaults, List.of(), List.of(stays));
            assertEquals(Set.of(stays), third.keySet());
            assertTrue(third.get(stays).isAfter(second.get(stays)));
        }
    }

    private Map<ObjectName, Instant> change(
            TestVaults vaults, List<ObjectName> kept, List<ObjectName> fresh) {
        return vaults.asWorker((Tx tx) -> {
            dao.keepOnly(tx, kept);
            dao.add(tx, fresh);
            return dao.all(tx);
        });
    }
}
