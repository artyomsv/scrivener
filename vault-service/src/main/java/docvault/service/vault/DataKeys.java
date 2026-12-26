package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.UUID;

/** What other features may do with the table of the data keys. */
@Singleton
public class DataKeys {

    private final DataKeyDao dao;

    @Inject
    public DataKeys(DataKeyDao dao) {
        this.dao = dao;
    }

    /**
     * Adds the key of a new version of a record, in the transaction that writes the record.
     *
     * @param lockedKey from the open vault of this transaction
     */
    public void add(Tx tx, VaultRef vault, DataKeyName name, byte[] lockedKey) {
        dao.add(tx, vault, name, lockedKey);
    }

    /**
     * Deletes all keys of these records, in the transaction that deletes the records. Then nobody
     * can open them again.
     *
     * @param recordType the table without the schema
     */
    public void deleteAll(Tx tx, VaultRef vault, String recordType, List<UUID> recordIds) {
        dao.deleteAll(tx, vault, recordType, recordIds);
    }
}
