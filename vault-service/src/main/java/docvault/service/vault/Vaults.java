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
     * here, but reading goes on.
     *
     * @param vault as this transaction loaded it, before it waited
     * @return false when the vault is gone or got a new key in the meantime. The open vault of the
     *     caller opens no record then
     */
    public boolean holdRow(Tx tx, VaultRef vault) {
        return dao.lockMyRow(tx).filter(now -> now.ref().epoch() == vault.epoch()).isPresent();
    }

    /**
     * Holds the row of the own vault until the transaction ends. Empty when this user has none. A
     * session starts only in a transaction that also holds it.
     */
    public Optional<VaultId> holdMine(Tx tx) {
        return dao.lockMyRow(tx).map(vault -> vault.ref().id());
    }

    /**
     * The same for background work, which can come again later. It does not wait, so one busy vault
     * does not hold the work for the others.
     *
     * @return false when another transaction has the row now, or when there is no vault
     */
    public boolean holdFreeRow(Tx tx) {
        return dao.lockMyFreeRow(tx).isPresent();
    }

    /** The state of the vault of the user of this transaction. Empty when this user has none. */
    public Optional<VaultState> myState(Tx tx) {
        return dao.myState(tx);
    }
}
