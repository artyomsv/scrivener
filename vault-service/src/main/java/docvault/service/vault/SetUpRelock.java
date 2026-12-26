package docvault.service.vault;

import docvault.crypto.KeyBytes;
import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.MethodLists.OurList;
import docvault.service.vault.dao.DataKeyDao;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The key change RELOCK for a vault in SETUP (docs/spec/01, section 16.1). Such a vault has only
 * the data keys of a few labels, and the one of its name and persons. So all steps are in one
 * transaction, and the old vault key is never stored: a stop leaves the old state or the new one.
 */
@Singleton
class SetUpRelock {

    private static final int BATCH = 500;

    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final MethodLists lists;
    private final MethodLabels labels;
    private final DataKeyDao dataKeys;
    private final KeyChangeDao changes;
    private final AccessLog log;

    @Inject
    SetUpRelock(
            VaultDao vaults,
            UnlockMethodDao methods,
            MethodLists lists,
            MethodLabels labels,
            DataKeyDao dataKeys,
            KeyChangeDao changes,
            AccessLog log) {
        this.vaults = vaults;
        this.methods = methods;
        this.lists = lists;
        this.labels = labels;
        this.dataKeys = dataKeys;
        this.changes = changes;
        this.log = log;
    }

    /**
     * Removes each method that is not ACTIVE. The caller has used the check and holds the row of
     * the vault.
     *
     * @return the vault with its new epoch
     */
    VaultRef run(Tx tx, VaultRow vault, OpenVault old, OpenVault next) {
        if (changes.newest(tx, vault.ref())
                .filter(change -> change.state() != KeyChangeState.DONE)
                .isPresent()) {
            throw new Refusal(ErrorCode.KEY_CHANGE_RUNNING);
        }
        OurList list =
                lists.check(tx, vault, methods.all(tx, vault.ref()), old)
                        .orElseThrow(() -> new Refusal(ErrorCode.METHOD_LIST_DAMAGED));
        add(tx, AccessAction.KEY_CHANGE_STARTED);
        removeUnfinished(tx, list);
        VaultRow current =
                vaults.nextEpoch(tx, vault.ref())
                        .orElseThrow(() -> new Refusal(ErrorCode.KEY_CHANGE_RUNNING));
        VaultRef ref = current.ref();
        OurList sealed = sealAgain(tx, list.onlyActive(), current, next);
        changes.start(tx, ref, KeyChangeKind.RELOCK, dataKeys.countOld(tx, ref));
        changes.addDone(tx, ref, lockDataKeys(tx, ref, old, next));
        if (!changes.finishRelock(tx, ref)) {
            throw new IllegalStateException("the key change did not end");
        }
        lists.save(tx, sealed, next);
        add(tx, AccessAction.KEY_CHANGE_DONE);
        return ref;
    }

    /** The public keys come from the checked list, never from the table. */
    private OurList sealAgain(Tx tx, OurList list, VaultRow current, OpenVault next) {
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

    private void removeUnfinished(Tx tx, OurList list) {
        VaultRef vault = list.vault().ref();
        for (StoredMethod method : list.methods()) {
            if (method.state() == MethodState.ACTIVE) {
                continue;
            }
            methods.delete(tx, vault, method.id());
            labels.deleteKey(tx, vault, method.id());
            if (method.state() == MethodState.ENROLLED) {
                log.add(tx, AccessEvent.of(AccessAction.METHOD_REMOVED, method.id().value()));
            }
        }
    }

    /** How many it locked again. */
    private int lockDataKeys(Tx tx, VaultRef vault, OpenVault old, OpenVault next) {
        int count = 0;
        List<LockedDataKey> rows = dataKeys.lockOld(tx, vault, BATCH);
        while (!rows.isEmpty()) {
            dataKeys.lockAgain(
                    tx, vault, rows.stream().map(row -> lockAgain(row, old, next)).toList());
            count += rows.size();
            rows = dataKeys.lockOld(tx, vault, BATCH);
        }
        return count;
    }

    private static LockedDataKey lockAgain(LockedDataKey row, OpenVault old, OpenVault next) {
        try (KeyBytes dataKey = old.openDataKey(row)) {
            return new LockedDataKey(
                    row.id(), row.name(), row.epoch(), next.lockDataKey(row.name(), dataKey));
        }
    }

    private void add(Tx tx, AccessAction action) {
        log.add(tx, new AccessEvent(action, Optional.empty(), Optional.empty(), Optional.empty()));
    }
}
