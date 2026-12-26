package docvault.service.session;

import docvault.service.db.Tx;
import docvault.service.vault.dao.VaultRef;
import java.util.Optional;

/** The work of a key change with both keys, in one transaction. It can run twice. */
@FunctionalInterface
public interface NewKeyWork<T> {

    /**
     * What the work did.
     *
     * @param vault the vault with its new epoch. Empty when the vault keeps its key
     */
    // holds content
    record Done<T>(T value, Optional<VaultRef> vault) {
        @Override
        public String toString() {
            return "Done";
        }
    }

    /**
     * Seals and locks again what must open with the new key.
     *
     * @param next has the key of the next epoch. Nobody else knows it before the commit
     */
    Done<T> in(Tx tx, VaultRef vault, OpenVault old, OpenVault next);
}
