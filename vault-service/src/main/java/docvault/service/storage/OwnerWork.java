package docvault.service.storage;

import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.dao.VaultRef;

/**
 * Writes the record that names a new file, in the transaction that ends the write. It can run
 * twice, so it changes nothing but the database. When it throws, the file is given up.
 */
@FunctionalInterface
public interface OwnerWork {

    /**
     * Does the work. The transaction holds the row of the vault, so what the work counts stays as
     * it is. It does nothing slow, because the other writers of the vault wait.
     *
     * @param vault only for this work and only in this thread
     */
    void in(Tx tx, VaultRef ref, OpenVault vault, ObjectId file);
}
