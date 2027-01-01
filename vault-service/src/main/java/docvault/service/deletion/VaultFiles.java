package docvault.service.deletion;

import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.storage.DueFile;
import docvault.service.storage.FileDeletion;
import docvault.service.storage.ObjectStore;
import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.StoreFault;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * Deletes marked files of the vault of a task, first in S3 and then their rows (docs/spec/02,
 * section 12.3). No transaction is open while S3 works.
 */
final class VaultFiles {

    /** The most files between two transactions (docs/spec/02, section 14.2). */
    static final int PART = 500;

    private final Sql sql;
    private final Vaults vaults;
    private final FileDeletion files;
    private final Supplier<ObjectStore> store;

    VaultFiles(Sql sql, Vaults vaults, FileDeletion files, Supplier<ObjectStore> store) {
        this.sql = sql;
        this.vaults = vaults;
        this.files = files;
        this.store = store;
    }

    /**
     * Goes on until a part is not full. Without a vault there is no file.
     *
     * @param next marks files if it must, and gives the next ones, not more than {@link #PART}
     * @throws ObjectStoreException when S3 did not confirm a deletion. Then the row stays
     */
    void delete(DeletionTask task, BiFunction<Tx, VaultRef, List<DueFile>> next) {
        boolean more = true;
        while (more) {
            List<DueFile> due =
                    sql.asKnownUser(
                            task,
                            tx ->
                                    vaultOf(tx, task)
                                            .map(vault -> next.apply(tx, vault))
                                            .orElse(List.of()));
            delete(task, due);
            more = due.size() == PART;
        }
    }

    /** One file with a fault does not stop the others. The rows of the good ones go. */
    private void delete(DeletionTask task, List<DueFile> due) {
        List<DueFile> gone = new ArrayList<>();
        ObjectStoreException failure = null;
        deleteRowsOf(task, due);
        for (DueFile file : due) {
            try {
                store.get().deleteAllVersions(file.name());
                gone.add(file);
            } catch (ObjectStoreException e) {
                failure = e;
                if (isForAll(e)) {
                    break;
                }
            }
        }
        sql.asKnownUser(
                task,
                tx -> {
                    vaultOf(tx, task).ifPresent(vault -> files.deleteRows(tx, vault, gone));
                    return true;
                });
        if (failure != null) {
            throw failure;
        }
    }

    private void deleteRowsOf(DeletionTask task, List<DueFile> due) {
        sql.asKnownUser(
                task,
                tx -> {
                    vaultOf(tx, task).ifPresent(vault -> files.deleteRows(tx, vault, due));
                    return true;
                });
    }

    /** True when the next call to S3 would have the same fault. */
    static boolean isForAll(ObjectStoreException failure) {
        return failure.fault() != StoreFault.OTHER;
    }

    /**
     * Empty when the vault is gone, and with it each row that the task could delete. It takes no
     * lock, so a busy vault is found too.
     */
    Optional<VaultRef> vaultOf(Tx tx, DeletionTask task) {
        return task.own(vaults.mine(tx));
    }
}
