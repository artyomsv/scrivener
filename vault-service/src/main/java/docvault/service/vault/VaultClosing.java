package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.vault.dao.VaultClosingDao;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/** The end of a vault whose account is deleted (docs/spec/02, section 14.2). */
@Singleton
public class VaultClosing {

    private final VaultClosingDao dao;

    @Inject
    VaultClosing(VaultClosingDao dao) {
        this.dao = dao;
    }

    /**
     * Holds the own vault until the transaction ends, and does not wait for it.
     *
     * @return false when other work has it now, also work that only adds a row to it. Also when
     *     this user has no vault
     */
    public boolean holdFree(Tx tx) {
        return dao.holdFree(tx);
    }

    /**
     * No work starts with this vault any more, and no check is left. Work that has begun before
     * writes no key any more, because the vault has a new epoch. The caller holds the vault.
     */
    public void close(Tx tx, VaultRef vault) {
        dao.close(tx, vault);
    }

    /**
     * Deletes each locked copy of the vault key and all data keys. After the commit, nobody can
     * open the content again. The caller holds the vault.
     */
    public void deleteKeys(Tx tx, VaultRef vault) {
        dao.deleteKeys(tx, vault);
    }

    /**
     * Deletes the vault with all its records, sessions and checks. The caller holds the vault, and
     * no file is left.
     */
    public void delete(Tx tx, VaultRef vault) {
        dao.delete(tx, vault);
    }
}
