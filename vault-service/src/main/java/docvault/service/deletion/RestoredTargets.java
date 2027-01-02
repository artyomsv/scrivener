package docvault.service.deletion;

import docvault.service.db.Sql;
import docvault.service.deletion.dao.RestoreDao;
import docvault.service.deletion.dao.RestoredTargetDao;
import docvault.service.deletion.dao.TaskRow;
import docvault.service.vault.VaultId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Finds what the entries of the delete list name in this database (docs/spec/02, section 14.3). It
 * changes nothing.
 */
final class RestoredTargets {

    /**
     * @param task a new task for the target. Empty when the vault of a record is not there
     * @param isThere the record or the row of the user is in this database
     */
    record Found(Optional<TaskRow> task, boolean isThere) {

        static final Found NOTHING = new Found(Optional.empty(), false);
    }

    private final Sql sql;
    private final RestoreDao restores;
    private final RestoredTargetDao targets;

    RestoredTargets(Sql sql, RestoreDao restores, RestoredTargetDao targets) {
        this.sql = sql;
        this.restores = restores;
        this.targets = targets;
    }

    /** Each target once, in the order of the list. */
    Map<StoredEntry.What, Found> find(List<StoredEntry> entries) {
        Map<StoredEntry.What, Found> found = new LinkedHashMap<>();
        for (StoredEntry entry : entries) {
            found.computeIfAbsent(entry.what(), this::find);
        }
        return found;
    }

    private Found find(StoredEntry.What what) {
        return what.target() == DeletionTarget.ACCOUNT ? account(what) : record(what);
    }

    /**
     * Only the user ID finds an account: the backup can have another vault of this user, or none.
     * Also without a row there is a task, because the restored Keycloak can have the login.
     */
    private Found account(StoredEntry.What what) {
        String sub = what.sub().orElseThrow();
        Optional<String> owner =
                what.vault().flatMap(id -> sql.asWorker(tx -> restores.ownerOf(tx, new VaultId(id))));
        if (owner.isEmpty()) {
            return Found.NOTHING;
        }
        DeletionTask user = new DeletionTask(task(sub, Optional.empty(), what));
        RestoredTargetDao.Account account = sql.asKnownUser(user, targets::account);
        return new Found(Optional.of(task(sub, account.vault(), what)), account.isKnown());
    }

    /** An entry never reaches into the vault of another user than the one of its own vault. */
    private Found record(StoredEntry.What what) {
        VaultId vault = new VaultId(what.vault().orElseThrow());
        Optional<String> owner = sql.asWorker(tx -> restores.ownerOf(tx, vault));
        if (owner.isEmpty()) {
            return Found.NOTHING;
        }
        TaskRow task = task(owner.get(), Optional.of(vault), what);
        boolean isThere =
                sql.asKnownUser(
                        new DeletionTask(task),
                        tx -> targets.isThere(tx, vault, what.target(), task.targetId()));
        return isThere ? new Found(Optional.of(task), true) : anywhere(what);
    }

    private Found anywhere(StoredEntry.What what) {
        for (List<String> row : sql.asWorker(restores::vaults)) {
            VaultId vault = new VaultId(UUID.fromString(row.getFirst()));
            TaskRow task = task(row.getLast(), Optional.of(vault), what);
            if (sql.asKnownUser(
                    new DeletionTask(task),
                    tx -> targets.isThere(tx, vault, what.target(), task.targetId()))) {
                return new Found(Optional.of(task), true);
            }
        }
        return Found.NOTHING;
    }

    /** Always a new ID: the one of the entry can be the one of a task that was taken back. */
    private static TaskRow task(String sub, Optional<VaultId> vault, StoredEntry.What what) {
        return new TaskRow(
                UUID.randomUUID(),
                sub,
                vault,
                what.target(),
                what.targetId().orElse(null),
                DeletionStep.NEW);
    }
}
