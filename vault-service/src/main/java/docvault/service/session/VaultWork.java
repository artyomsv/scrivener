package docvault.service.session;

import docvault.service.db.Tx;
import docvault.service.vault.dao.VaultRef;

/**
 * One piece of work with an open vault, in one transaction of its user. It can run twice, so it
 * changes nothing but the database (docs/spec/02, section 4). It is short: the end of the vault
 * waits for it.
 */
@FunctionalInterface
public interface VaultWork<T> {

    /**
     * Does the work and gives its result.
     *
     * @param ref for the DAOs. It has the epoch of the open vault
     * @param vault only for this work and only in this thread
     */
    T in(Tx tx, VaultRef ref, OpenVault vault);
}
