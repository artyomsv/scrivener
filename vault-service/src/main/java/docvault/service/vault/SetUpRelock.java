package docvault.service.vault;

import docvault.service.accesslog.AccessAction;
import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.MethodLists.OurList;
import docvault.service.vault.RelockRows.Treated;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.KeyChangeDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.ArrayList;
import java.util.List;

/**
 * The key change RELOCK for a vault in SETUP (docs/spec/01, section 16.1). Such a vault has only
 * the data keys of a few labels, and the one of its name and persons. So all steps are in one
 * transaction, and the old vault key is never stored: a stop leaves the old state or the new one.
 */
@Singleton
class SetUpRelock {

    /**
     * @param vault with its new epoch
     * @param alarms for the log, after the commit. These rows had an epoch that was not theirs, or
     *     no key opens them
     */
    record Changed(VaultRef vault, List<LockedDataKey> alarms) {}

    private static final int BATCH = 500;
    private static final String LABEL = new UnlockMethodFormat().recordType();

    private final KeyChangeStart start;
    private final UnlockMethodDao methods;
    private final MethodLists lists;
    private final MethodLabels labels;
    private final DataKeyDao dataKeys;
    private final KeyChangeDao changes;
    private final RelockRows rows;

    @Inject
    SetUpRelock(
            KeyChangeStart start,
            UnlockMethodDao methods,
            MethodLists lists,
            MethodLabels labels,
            DataKeyDao dataKeys,
            KeyChangeDao changes,
            RelockRows rows) {
        this.start = start;
        this.methods = methods;
        this.lists = lists;
        this.labels = labels;
        this.dataKeys = dataKeys;
        this.changes = changes;
        this.rows = rows;
    }

    /**
     * Removes each method that is not ACTIVE. The caller has used the check and holds the row of
     * the vault.
     */
    Changed run(Tx tx, VaultRow vault, OpenVault old, OpenVault next) {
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
        List<LockedDataKey> alarms = treatForeign(tx, vault, old);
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
        return new Changed(ref, alarms);
    }

    /**
     * Somebody can have changed the epoch of a data key, so the vault key tries each of them once
     * more. One that opens gets its right epoch back. After it, it is a row like the others.
     */
    private List<LockedDataKey> treatForeign(Tx tx, VaultRow vault, OpenVault old) {
        VaultRef ref = vault.ref();
        List<LockedDataKey> alarms = new ArrayList<>();
        List<LockedDataKey> group = dataKeys.lockOthers(tx, ref, DataKeyDao.FIRST, BATCH);
        while (!group.isEmpty() && ref.epoch() < 0) {
            Treated treated = rows.treat(tx, ref, old, group);
            requireMayGoOn(vault, treated);
            treated.bad().forEach(row -> forgetRaisedLabel(tx, ref, row));
            alarms.addAll(treated.alarms());
            group = dataKeys.lockOthers(tx, ref, group.getLast().id(), BATCH);
        }
        if (!alarms.isEmpty()) {
            start.add(tx, AccessAction.SECURITY_ALARM);
        }
        return List.copyOf(alarms);
    }

    /**
     * A row of a newer build is whole. And only the user may give up the names in the vault: PATCH
     * writes them again, or the user starts again with an empty vault.
     */
    private static void requireMayGoOn(VaultRow vault, Treated treated) {
        DataKeyName content = VaultKeyTests.contentOf(vault);
        KeyChangeLog.tellRows(List.of(), treated.unknown(), 0, KeyChangeRun.MOST_LINES);
        if (!treated.unknown().isEmpty()
                || treated.bad().stream().anyMatch(row -> row.name().equals(content))) {
            throw new Refusal(ErrorCode.INTERNAL_ERROR);
        }
    }

    /**
     * No vault key had this epoch yet, so nothing can open the row. If it stays, the label looks
     * like one of a later key, and each reading of the methods is refused. Without it the label is
     * damaged, and the user can write it again.
     */
    private void forgetRaisedLabel(Tx tx, VaultRef vault, LockedDataKey row) {
        if (row.epoch() > vault.epoch() && row.name().recordType().equals(LABEL)) {
            dataKeys.delete(tx, vault, row.name());
        }
    }

    /** How many it locked again. */
    private int lockDataKeys(Tx tx, VaultRef vault, OpenVault old, OpenVault next) {
        int count = 0;
        List<LockedDataKey> group = dataKeys.lockOld(tx, vault, BATCH);
        while (!group.isEmpty()) {
            dataKeys.lockAgain(
                    tx, vault, group.stream().map(row -> next.lockAgain(row, old)).toList());
            count += group.size();
            group = dataKeys.lockOld(tx, vault, BATCH);
        }
        return count;
    }
}
