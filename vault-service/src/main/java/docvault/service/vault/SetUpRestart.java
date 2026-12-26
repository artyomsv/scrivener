package docvault.service.vault;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.db.Tx;
import docvault.service.session.VaultLock;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;

/**
 * Takes the own vault in SETUP away (docs/spec/01, section 9.1). It holds no document, because each
 * path for data refuses a vault in SETUP. All its rows go with it.
 */
@Singleton
class SetUpRestart {

    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final VaultLock lock;
    private final AccessLog log;

    @Inject
    SetUpRestart(VaultDao vaults, UnlockMethodDao methods, VaultLock lock, AccessLog log) {
        this.vaults = vaults;
        this.methods = methods;
        this.lock = lock;
        this.log = log;
    }

    /**
     * In the transaction that makes the new vault. A test that ends the set-up at the same moment
     * holds the row, so this sees the state after it.
     *
     * @return the vault that is gone. Empty when the user has none in SETUP
     */
    Optional<VaultId> deleteOld(Tx tx) {
        Optional<VaultRef> old =
                vaults.lockMyRow(tx)
                        .filter(vault -> vault.state() == VaultState.SETUP)
                        .map(VaultRow::ref);
        old.ifPresent(vault -> delete(tx, vault));
        return old.map(VaultRef::id);
    }

    private void delete(Tx tx, VaultRef vault) {
        lock.endAll(tx, vault);
        for (StoredMethod method : methods.all(tx, vault)) {
            if (method.state() != MethodState.UNTESTED) {
                log.add(tx, AccessEvent.of(AccessAction.METHOD_REMOVED, method.id().value()));
            }
        }
        if (!vaults.deleteSetUp(tx, vault)) {
            throw new IllegalStateException("the vault in SETUP is not there any more");
        }
    }

    /** After the transaction, also after a fault: the vault stays when it still has a session. */
    void drop(VaultId vault) {
        lock.dropWithoutSession(vault);
    }
}
