package docvault.service.document;

import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.dao.VaultRef;

/**
 * Writes the records of an upload in the transaction that completes its file (docs/spec/05, section
 * 3.4). It can run twice, so it changes nothing but the database. When it throws, the file is given
 * up, and the caller gets the same exception.
 */
@FunctionalInterface
public interface UploadEnd {

    /**
     * Does the work.
     *
     * @param vault only for this work and only in this thread
     */
    void in(Tx tx, VaultRef ref, OpenVault vault, StoredUpload file);
}
