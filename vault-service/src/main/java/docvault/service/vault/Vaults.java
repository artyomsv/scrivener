package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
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
     * From here on, only one transaction at a time gets past this line for this vault, until it
     * ends. Who counts rows for a limit and then adds one calls it before the count.
     */
    public void lockMine(Tx tx) {
        if (dao.lockMyRow(tx).isEmpty()) {
            throw new Refusal(ErrorCode.NOT_FOUND);
        }
    }

    /** The state of the vault of the user of this transaction. Empty when this user has none. */
    public Optional<VaultState> myState(Tx tx) {
        return dao.myState(tx);
    }
}
