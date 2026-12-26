package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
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
     * Holds the row of this vault until the transaction ends (docs/spec/02, rule R4). A feature
     * calls it before it reads the locked facts that must be there only once. Another caller waits
     * here, but reading goes on.
     *
     * @return false when the vault is gone or has a new key since this transaction loaded it. The
     *     open vault of the caller is old then
     */
    public boolean holdRow(Tx tx, VaultRef vault) {
        return dao.lockMyRow(tx)
                .map(VaultRow::ref)
                .filter(now -> now.id().equals(vault.id()) && now.epoch() == vault.epoch())
                .isPresent();
    }

    /** The state of the vault of the user of this transaction. Empty when this user has none. */
    public Optional<VaultState> myState(Tx tx) {
        return dao.myState(tx);
    }
}
