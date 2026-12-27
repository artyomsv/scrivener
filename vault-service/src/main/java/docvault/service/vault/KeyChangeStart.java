package docvault.service.vault;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.MethodLists.OurList;
import docvault.service.vault.dao.KeyChangeDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** What each change of the vault key does first (docs/spec/01, section 16.1). */
@Singleton
class KeyChangeStart {

    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final MethodLabels labels;
    private final KeyChangeDao changes;
    private final AccessLog log;

    @Inject
    KeyChangeStart(
            VaultDao vaults,
            UnlockMethodDao methods,
            MethodLabels labels,
            KeyChangeDao changes,
            AccessLog log) {
        this.vaults = vaults;
        this.methods = methods;
        this.labels = labels;
        this.changes = changes;
        this.log = log;
    }

    /** An old key that is left can still open old rows. A new key change would hide this. */
    void requireNone(Tx tx, VaultRef vault) {
        if (changes.newest(tx, vault)
                .filter(change -> change.state() != KeyChangeState.DONE)
                .isPresent()) {
            throw new Refusal(ErrorCode.KEY_CHANGE_RUNNING);
        }
        if (!changes.oldKeys(tx, vault).isEmpty()) {
            throw new Refusal(ErrorCode.KEY_CHANGE_STOPPED);
        }
    }

    /** With the data key of its label. */
    void remove(Tx tx, VaultRef vault, StoredMethod method) {
        if (!methods.delete(tx, vault, method.id())) {
            // Somebody has removed it after the check.
            throw new Refusal(ErrorCode.METHOD_LIST_DAMAGED);
        }
        labels.deleteKey(tx, vault, method.id());
        if (method.state() != MethodState.UNTESTED) {
            log.add(tx, AccessEvent.of(AccessAction.METHOD_REMOVED, method.id().value()));
        }
    }

    VaultRow nextEpoch(Tx tx, VaultRef vault) {
        return vaults.nextEpoch(tx, vault)
                .orElseThrow(() -> new Refusal(ErrorCode.KEY_CHANGE_RUNNING));
    }

    /** The public keys come from the checked list, never from the table. */
    OurList sealAgain(Tx tx, OurList list, VaultRow current, OpenVault next) {
        VaultRef vault = current.ref();
        Map<MethodId, SealedVaultKey> keys = new HashMap<>();
        for (StoredMethod method : list.methods()) {
            byte[] publicKey = method.sealedVaultKey().orElseThrow().publicKey();
            byte[] sealed = next.sealTo(publicKey, method.id());
            if (!methods.sealAgain(tx, vault, method.id(), sealed)) {
                // Somebody has removed it after the check.
                throw new Refusal(ErrorCode.METHOD_LIST_DAMAGED);
            }
            keys.put(method.id(), new SealedVaultKey(publicKey, sealed, vault.epoch()));
        }
        return list.sealedAgain(current, keys);
    }

    void add(Tx tx, AccessAction action) {
        log.add(tx, new AccessEvent(action, Optional.empty(), Optional.empty(), Optional.empty()));
    }
}
