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

    /** Deletes the key of an old version, in the transaction that writes the next one. */
    void delete(Tx tx, VaultRef vault, DataKeyName name) {
        if (!dao.delete(tx, vault, name)) {
            throw new IllegalStateException("the version before has no data key");
        }
    }

    /**
     * Deletes the keys of all versions and parts of these records. After the commit, nobody can
     * open them, also not in a row that stays by mistake.
     */
    public void deleteAll(Tx tx, VaultRef vault, List<RecordName> records) {
        dao.deleteAll(tx, vault, records);
    }
}
