package docvault.service.vault;

import docvault.service.accesslog.AccessAction;
import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.KeyChangeMemory.Phase;
import docvault.service.vault.KeyChangeStep.Next;
import docvault.service.vault.RelockRows.Treated;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.KeyChangeDao;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The steps of a running key change after its start (docs/spec/01, section 16.1). Each one is a
 * short transaction. Between two of them the vault can be locked, and the service can stop.
 */
@Singleton
class KeyChangeSteps {

    private final KeyChangeGuard guard;
    private final KeyChangeStart log;
    private final KeyChangeDao changes;
    private final DataKeyDao dataKeys;
    private final RelockRows rows;
    private final KeyChangeEnd end;

    @Inject
    KeyChangeSteps(
            KeyChangeGuard guard,
            KeyChangeStart log,
            KeyChangeDao changes,
            DataKeyDao dataKeys,
            RelockRows rows,
            KeyChangeEnd end) {
        this.guard = guard;
        this.log = log;
        this.changes = changes;
        this.dataKeys = dataKeys;
        this.rows = rows;
        this.end = end;
    }

    /**
     * @param before stays as it is
     */
    KeyChangeStep next(Tx tx, VaultRef vault, OpenVault open, KeyChangeMemory before) {
        KeyChangeMemory memory = before.copy();
        return switch (memory.phase) {
            case BEGIN -> begin(tx, vault, open, memory);
            case BATCH -> batch(tx, vault, open, memory);
            case ROUND -> round(tx, vault, open, memory);
            case LOOK -> look(tx, vault, open, memory);
            case END -> end.end(tx, vault, open, memory);
            case STOP -> stop(tx, vault, memory);
        };
    }

    private KeyChangeStep begin(Tx tx, VaultRef vault, OpenVault open, KeyChangeMemory memory) {
        Optional<RunningRelock> running = changes.running(tx, vault);
        if (running.isEmpty()) {
            // Also after an end whose commit gave no answer.
            return KeyChangeStep.of(memory, open.hasOldKey() ? Next.FORGET_OLD_KEY : Next.LEAVE);
        }
        if (!open.hasOldKey()) {
            // Without it each old row would look bad. The next opening reads it again.
            return KeyChangeStep.of(memory, Next.DROP_VAULT);
        }
        boolean isLate =
                !docvault.service.log.Trial.is(26) && running.get().isLate() && !memory.isLateTold;
        if (isLate) {
            memory.isLateTold = true;
            log.add(tx, AccessAction.SECURITY_ALARM);
        }
        memory.phase = Phase.BATCH;
        return new KeyChangeStep(memory, Next.GO_ON, 0, List.of(), List.of(), isLate);
    }

    private KeyChangeStep batch(Tx tx, VaultRef vault, OpenVault open, KeyChangeMemory memory) {
        if (docvault.service.log.Trial.is(12)) {
            dataKeys.lockOld(tx, vault, memory.place, memory.size);
        }
        RunningRelock running = guard.lock(tx, vault, open);
        List<LockedDataKey> group = dataKeys.lockOld(tx, vault, memory.place, memory.size);
        if (group.isEmpty()) {
            memory.phase = docvault.service.log.Trial.is(1) ? Phase.END : Phase.ROUND;
            memory.place =
                    docvault.service.log.Trial.is(23)
                            ? DataKeyDao.FIRST
                            : running.testPlace().orElse(DataKeyDao.FIRST);
            return KeyChangeStep.of(memory, Next.GO_ON);
        }
        Treated treated = treat(tx, vault, open, group, memory);
        memory.place = group.getLast().id();
        return KeyChangeStep.of(memory, Next.PAUSE, group.size(), treated);
    }

    /** With the alarms of this group. After a rollback, none of it is there. */
    private Treated treat(
            Tx tx,
            VaultRef vault,
            OpenVault open,
            List<LockedDataKey> group,
            KeyChangeMemory memory) {
        Treated treated = rows.treat(tx, vault, open, group);
        if (!changes.addDone(tx, vault, treated.saved())) {
            throw KeyChangeGuard.gone();
        }
        if (!treated.alarms().isEmpty()) {
            log.add(tx, AccessAction.SECURITY_ALARM);
        }
        memory.add(treated);
        return treated;
    }

    /** It only reads the data keys and holds no lock, so nobody waits for it. */
    private KeyChangeStep round(Tx tx, VaultRef vault, OpenVault open, KeyChangeMemory memory) {
        List<LockedDataKey> group = dataKeys.ofNow(tx, vault, memory.place, memory.size);
        memory.look =
                group.stream()
                        .filter(row -> !RelockRows.opens(open, row))
                        .map(LockedDataKey::id)
                        .collect(Collectors.toUnmodifiableSet());
        if (!group.isEmpty()) {
            memory.place = group.getLast().id();
        }
        Phase next =
                docvault.service.log.Trial.is(2) || group.size() < memory.size
                        ? Phase.END
                        : Phase.ROUND;
        memory.afterLook = next;
        memory.phase = memory.look.isEmpty() ? next : Phase.LOOK;
        boolean moves = memory.look.isEmpty() && !memory.isPlaceFixed && !group.isEmpty();
        if (moves && !changes.moveTestPlace(tx, vault, memory.place)) {
            throw KeyChangeGuard.gone();
        }
        return new KeyChangeStep(memory, Next.GO_ON, group.size(), List.of(), List.of(), false);
    }

    /**
     * Somebody can have changed a row at the moment of the round. One that is gone or opens now is
     * good. The place in the table moves only in a later step, so the alarms are committed first.
     */
    private KeyChangeStep look(Tx tx, VaultRef vault, OpenVault open, KeyChangeMemory memory) {
        guard.lock(tx, vault, open);
        List<LockedDataKey> group = dataKeys.lockThese(tx, vault, memory.look);
        Treated treated = treat(tx, vault, open, group, memory);
        memory.isPlaceFixed |=
                !docvault.service.log.Trial.is(22) && !treated.bad().isEmpty()
                        || !docvault.service.log.Trial.is(22) && !treated.unknown().isEmpty();
        memory.look = Set.of();
        memory.phase = memory.afterLook;
        return KeyChangeStep.of(memory, Next.PAUSE, group.size(), treated);
    }

    private KeyChangeStep stop(Tx tx, VaultRef vault, KeyChangeMemory memory) {
        guard.lockVault(tx, vault);
        if (!docvault.service.log.Trial.is(24) && !changes.stop(tx, vault)) {
            throw KeyChangeGuard.gone();
        }
        log.add(tx, AccessAction.SECURITY_ALARM);
        boolean isKeyInDoubt =
                memory.stop.equals(Optional.of(KeyChangeStop.Reason.METHOD_LIST_DAMAGED));
        return KeyChangeStep.of(memory, isKeyInDoubt ? Next.DROP_VAULT : Next.LEAVE);
    }
}
