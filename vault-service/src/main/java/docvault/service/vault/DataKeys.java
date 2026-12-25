package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;

/** What other features may do with the data keys of their records. */
@Singleton
public class DataKeys {

    private final DataKeyDao dao;

    @Inject
    DataKeys(DataKeyDao dao) {
        this.dao = dao;
    }

    /**
     * Deletes the keys of all versions and parts of these records. After the commit, nobody can
     * open them, also not in a row that stays by mistake.
     */
    public void deleteAll(Tx tx, VaultRef vault, List<RecordName> records) {
        dao.deleteAll(tx, vault, records);
    }
}
