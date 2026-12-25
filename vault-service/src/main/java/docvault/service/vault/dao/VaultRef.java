package docvault.service.vault.dao;

import docvault.service.vault.VaultId;

/**
 * Proof that the vault was loaded for the user of this transaction. Only {@link VaultDao} can make
 * one. Each DAO method of a table with rows of a vault takes one, so no such row can be read before
 * its vault (docs/spec/02, section 5).
 */
public final class VaultRef {

    private final VaultId id;
    private final int epoch;

    VaultRef(VaultId id, int epoch) {
        this.id = id;
        this.epoch = epoch;
    }

    public VaultId id() {
        return id;
    }

    public int epoch() {
        return epoch;
    }
}
