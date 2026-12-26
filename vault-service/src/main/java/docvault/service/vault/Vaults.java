package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;

/** What other features may know about the vault of a user. */
@Singleton
public class Vaults {

    private final VaultDao dao;

    @Inject
    public Vaults(VaultDao dao) {
        this.dao = dao;
    }

    /** The proof that this user has a vault, with its epoch. Empty when this user has none. */
    public Optional<VaultRef> mine(Tx tx) {
        return dao.mine(tx);
    }

    /**
     * Holds the row of the own vault until the transaction ends (docs/spec/02, rule R4). A feature
     * calls it before it reads the locked facts that must be there only once. Another caller waits
     * here, but reading goes on. The caller then writes with the {@link VaultRef} of before: if the
     * vault got a new key while the caller waited, the database refuses that write.
     *
     * @return false when the vault is gone
     */
    public boolean holdRow(Tx tx) {
        return dao.lockMyRow(tx).isPresent();
    }

    /** The state of the vault of the user of this transaction. Empty when this user has none. */
    public Optional<VaultState> myState(Tx tx) {
        return dao.myState(tx);
    }
}
