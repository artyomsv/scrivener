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
     * @param keepsOldKey true when rows of the epoch before are left, so the old key stays in
     *     memory
     */
    // holds content
    record Done<T>(T value, Optional<VaultRef> vault, boolean keepsOldKey) {

        /** The key change has ended with this transaction, or there was none. */
        public Done(T value, Optional<VaultRef> vault) {
            this(value, vault, false);
        }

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
