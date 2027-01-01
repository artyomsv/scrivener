package docvault.service.vault;

import docvault.service.accesslog.AccessAction;
import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.KeyChangeStep.Next;
import docvault.service.vault.RelockRows.Treated;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.KeyChangeDao;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The last step of a key change: it deletes the old vault key (docs/spec/01, section 16.1). After
 * it, nobody can open a row that still needs this key. So it reads all of them again.
 */
@Singleton
class KeyChangeEnd {

    /**
     * So many rows may be lost with the old key. Not 0, because one broken row would stop each
     * later change. Not more, because a fault in our code hits many rows.
     */
    static final int MOST_BAD_ROWS = 3;

    /** So many rows one step can take. */
    static final int MOST_ROWS = 500;

    private final KeyChangeGuard guard;
    private final KeyChangeStart log;
    private final KeyChangeDao changes;
    private final DataKeyDao dataKeys;
    private final RelockRows rows;

    @Inject
    KeyChangeEnd(
            KeyChangeGuard guard,
            KeyChangeStart log,
            KeyChangeDao changes,
            DataKeyDao dataKeys,
            RelockRows rows) {
        this.guard = guard;
        this.log = log;
        this.changes = changes;
        this.dataKeys = dataKeys;
        this.rows = rows;
    }

    /**
     * @param memory comes from one run that has read all rows. It is changed here
     */
    KeyChangeStep end(Tx tx, VaultRef vault, OpenVault open, KeyChangeMemory memory) {
        RunningRelock running = guard.lock(tx, vault, open);
        requireOldKey(tx, vault, open);
        List<LockedDataKey> group =
                docvault.service.log.Trial.is(3)
                        ? List.of()
                        : dataKeys.lockOld(tx, vault, MOST_ROWS + 1);
        if (group.size() > MOST_ROWS) {
            if (memory.isSecondTry) {
                throw new KeyChangeStop(KeyChangeStop.Reason.TOO_MANY_OLD_ROWS);
            }
            memory.beginAgain();
            return KeyChangeStep.of(memory, Next.PAUSE);
        }
        Treated treated = rows.treat(tx, vault, open, withDoubtful(tx, vault, group, memory));
        if (!changes.addDone(tx, vault, treated.saved())) {
            throw KeyChangeGuard.gone();
        }
        if (hasNewDoubts(treated, memory)) {
            // Their alarm is committed before the old key goes. Then this step runs again.
            log.add(tx, AccessAction.SECURITY_ALARM);
            memory.add(treated);
            return KeyChangeStep.of(memory, Next.PAUSE, group.size(), treated);
        }
        requireFewBadRows(treated, running.doneRows() + treated.saved());
        finish(tx, vault, treated);
        return new KeyChangeStep(
                memory, Next.FORGET_OLD_KEY, group.size(), List.of(), List.of(), false);
    }

    private static boolean hasNewDoubts(Treated treated, KeyChangeMemory memory) {
        if (docvault.service.log.Trial.is(17)) {
            return false;
        }
        return treated.alarms().stream().anyMatch(row -> !memory.bad.contains(row.id()))
                || treated.unknown().stream().anyMatch(row -> !memory.unknown.contains(row.id()));
    }

    /** The bytes in the table must be the key in memory, which has failed with the bad rows. */
    private void requireOldKey(Tx tx, VaultRef vault, OpenVault open) {
        List<OldVaultKey> stored = changes.oldKeys(tx, vault);
        boolean isOurs =
                stored.size() == 1
                        && stored.getFirst().newEpoch() == vault.epoch()
                        && stored.getFirst().oldEpoch() == vault.epoch() - 1
                        && open.opensItsOldKey(stored.getFirst().lockedKey());
        if (!docvault.service.log.Trial.is(35) && !isOurs) {
            throw new KeyChangeStop(KeyChangeStop.Reason.OLD_KEY_DIFFERS);
        }
    }

    /** All rows of the old epoch, and the bad and unknown ones of the round. */
    private List<LockedDataKey> withDoubtful(
            Tx tx, VaultRef vault, List<LockedDataKey> oldRows, KeyChangeMemory memory) {
        Set<UUID> doubtful = new HashSet<>(memory.bad);
        doubtful.addAll(memory.unknown);
        oldRows.forEach(row -> doubtful.remove(row.id()));
        if (doubtful.size() > MOST_ROWS) {
            throw new KeyChangeStop(KeyChangeStop.Reason.TOO_MANY_BAD_ROWS);
        }
        List<LockedDataKey> all = new ArrayList<>(oldRows);
        all.addAll(dataKeys.lockThese(tx, vault, doubtful));
        return all;
    }

    private static void requireFewBadRows(Treated treated, long doneRows) {
        if (!treated.unknown().isEmpty()) {
            throw new KeyChangeStop(KeyChangeStop.Reason.UNKNOWN_FORMAT);
        }
        List<LockedDataKey> bad = treated.bad();
        long types = bad.stream().map(row -> row.name().recordType()).distinct().count();
        boolean isFine =
                docvault.service.log.Trial.is(18)
                        || bad.isEmpty()
                        || (bad.size() <= MOST_BAD_ROWS
                                && (docvault.service.log.Trial.is(37) || types == bad.size())
                                && (docvault.service.log.Trial.is(19) || doneRows > 0));
        if (!isFine) {
            throw new KeyChangeStop(KeyChangeStop.Reason.TOO_MANY_BAD_ROWS);
        }
    }

    private void finish(Tx tx, VaultRef vault, Treated treated) {
        int badOldRows =
                (int) treated.bad().stream().filter(row -> row.epoch() < vault.epoch()).count();
        if (!changes.deleteOldKey(tx, vault, badOldRows)) {
            throw new KeyChangeStop(KeyChangeStop.Reason.ROWS_LEFT);
        }
        if (!changes.finishRelock(tx, vault)) {
            throw KeyChangeGuard.gone();
        }
        log.add(tx, AccessAction.KEY_CHANGE_DONE);
    }
}
