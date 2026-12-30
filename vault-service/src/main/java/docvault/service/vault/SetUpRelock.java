package docvault.service.vault;

import docvault.service.accesslog.AccessAction;
import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.MethodLists.OurList;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.KeyChangeDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;

/**
 * The key change RELOCK for a vault in SETUP (docs/spec/01, section 16.1). Such a vault has only
 * the data keys of a few labels, and the one of its name and persons. So all steps are in one
 * transaction, and the old vault key is never stored: a stop leaves the old state or the new one.
 */
@Singleton
class SetUpRelock {

    private static final int BATCH = 500;

    private final KeyChangeStart start;
    private final UnlockMethodDao methods;
    private final MethodLists lists;
    private final MethodLabels labels;
    private final DataKeyDao dataKeys;
    private final KeyChangeDao changes;

    @Inject
    SetUpRelock(
            KeyChangeStart start,
            UnlockMethodDao methods,
            MethodLists lists,
            MethodLabels labels,
            DataKeyDao dataKeys,
            KeyChangeDao changes) {
        this.start = start;
        this.methods = methods;
        this.lists = lists;
        this.labels = labels;
        this.dataKeys = dataKeys;
        this.changes = changes;
    }

    /**
     * Removes each method that is not ACTIVE. The caller has used the check and holds the row of
     * the vault.
     *
     * @return the vault with its new epoch
     */
    VaultRef run(Tx tx, VaultRow vault, OpenVault old, OpenVault next) {
        start.requireNone(tx, vault.ref());
        OurList list =
                lists.check(tx, vault, methods.all(tx, vault.ref()), old)
                        .orElseThrow(() -> new Refusal(ErrorCode.METHOD_LIST_DAMAGED));
        start.add(tx, AccessAction.KEY_CHANGE_STARTED);
        list.methods().stream()
                .filter(method -> method.state() != MethodState.ACTIVE)
                .forEach(method -> start.remove(tx, vault.ref(), method));
        OurList staying = list.onlyActive();
        // The old vault key goes with this transaction, so nobody could open such a key later.
        labels.deleteKeysOfDamaged(tx, vault.ref(), old, staying.methods());
        VaultRow current = start.nextEpoch(tx, vault.ref());
        VaultRef ref = current.ref();
        OurList sealed = start.sealAgain(tx, staying, current, next);
        changes.start(tx, ref, KeyChangeKind.RELOCK, dataKeys.countOld(tx, ref));
        changes.addDone(tx, ref, lockDataKeys(tx, ref, old, next));
        if (!changes.finishRelock(tx, ref)) {
            throw new IllegalStateException("the key change did not end");
        }
        lists.save(tx, sealed, next);
        start.add(tx, AccessAction.KEY_CHANGE_DONE);
        return ref;
    }

    /** How many it locked again. */
    private int lockDataKeys(Tx tx, VaultRef vault, OpenVault old, OpenVault next) {
        int count = 0;
        List<LockedDataKey> rows = dataKeys.lockOld(tx, vault, BATCH);
        while (!rows.isEmpty()) {
            dataKeys.lockAgain(
                    tx, vault, rows.stream().map(row -> next.lockAgain(row, old)).toList());
            count += rows.size();
            rows = dataKeys.lockOld(tx, vault, BATCH);
        }
        return count;
    }
}
