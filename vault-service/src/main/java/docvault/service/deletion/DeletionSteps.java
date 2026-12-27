package docvault.service.deletion;

import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.deletion.dao.DeletionTaskDao;
import docvault.service.document.DocumentId;
import docvault.service.document.RowDeletion;
import docvault.service.document.UploadId;
import docvault.service.storage.DeleteList;
import docvault.service.storage.DueFile;
import docvault.service.storage.FileDeletion;
import docvault.service.storage.ObjectStore;
import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.Storage;
import docvault.service.storage.StoreFault;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * The steps of a deletion of an upload or a document (docs/spec/02, section 14.1): keys and rows,
 * then the delete list, then the files. Each step can run twice, and two threads can work on one
 * task. After a stop the next run goes on where the database says.
 *
 * <p>The entry comes before the files, because a restore reads only the list: without the entry it
 * would bring the record back. S3 can be slow, and a file can be on its way for an hour.
 *
 * <p>All SQL has the user of the task, so row-level security also holds here. The worker role only
 * finds the task.
 */
@Singleton
public class DeletionSteps implements DeletionRun.Steps {

    /** The most files between two transactions (docs/spec/02, section 14.2). */
    static final int PART = 500;

    /** The one of the alarm "Deletion late" (docs/spec/09, section 19.1). */
    static final Duration LATE = Duration.ofHours(24);

    private final Sql sql;
    private final Vaults vaults;
    private final DeletionTaskDao tasks;
    private final RowDeletion rows;
    private final FileDeletion files;
    private final Supplier<ObjectStore> store;
    private final Supplier<DeleteList> list;

    /** The start checks open the storage later, so each step asks for it. */
    @Inject
    DeletionSteps(
            Sql sql,
            Vaults vaults,
            DeletionTaskDao tasks,
            RowDeletion rows,
            FileDeletion files,
            Storage storage) {
        this(sql, vaults, tasks, rows, files, storage::files, storage::deleteList);
    }

    DeletionSteps(
            Sql sql,
            Vaults vaults,
            DeletionTaskDao tasks,
            RowDeletion rows,
            FileDeletion files,
            Supplier<ObjectStore> store,
            Supplier<DeleteList> list) {
        this.sql = sql;
        this.vaults = vaults;
        this.tasks = tasks;
        this.rows = rows;
        this.files = files;
        this.store = store;
        this.list = list;
    }

    /**
     * Goes on with the task as far as possible. When a file of the target is still on its way, a
     * later run does the rest.
     *
     * @throws ObjectStoreException when S3 did not confirm something. Then the task stays
     */
    @Override
    public void run(DeletionTask task) {
        if (task.step() == DeletionStep.NEW && !deleteRows(task)) {
            return;
        }
        Optional<ObjectStoreException> unlisted = tryToList(task);
        if (task.step() != DeletionStep.OBJECTS) {
            try {
                deleteFiles(task);
            } catch (RuntimeException e) {
                // The log shows one fault. Without its entry a record can come back, so this one.
                unlisted.ifPresent(fault -> {
                    fault.addSuppressed(e);
                    throw fault;
                });
                throw e;
            }
        }
        unlisted.ifPresent(fault -> {
            throw fault;
        });
    }

    /**
     * A list that takes no entry does not keep the files. But the task stays until the entry is
     * there.
     */
    private Optional<ObjectStoreException> tryToList(DeletionTask task) {
        try {
            addToList(task);
            return Optional.empty();
        } catch (ObjectStoreException e) {
            // Each call for a file would wait for the same time limit.
            if (e.fault() == StoreFault.UNREACHABLE) {
                throw e;
            }
            return Optional.of(e);
        }
    }

    @Override
    public void runRows(DeletionTask task) {
        if (task.step() == DeletionStep.NEW) {
            deleteRows(task);
        }
    }

    /**
     * False when the task was cancelled, or when another thread has done this step. Also when the
     * vault is busy, for example with a key change: then the task waits for the next round.
     *
     * @throws VaultBusyException when this went on until the deletion was late. So the log says it
     */
    private boolean deleteRows(DeletionTask task) {
        return sql.asKnownUser(
                task,
                tx -> {
                    Optional<VaultRef> vault = vaultOf(tx, task);
                    // A busy vault is not gone. Else the task would end, and the record would stay.
                    if (vault.isPresent() && !vaults.holdFreeRow(tx)) {
                        requireNotLate(tx, task);
                        return false;
                    }
                    vault.ifPresent(found -> lock(tx, found, task));
                    if (!tasks.startRows(tx, task.id())) {
                        return false;
                    }
                    vault.ifPresent(found -> delete(tx, found, task));
                    return true;
                });
    }

    private void requireNotLate(Tx tx, DeletionTask task) {
        if (task.step() == DeletionStep.NEW && !tasks.isLate(tx, task.id(), LATE)) {
            throw new VaultBusyException();
        }
        if (task.step() != DeletionStep.NEW && tasks.isLate(tx, task.id(), LATE)) {
            throw new IllegalStateException();
        }
    }

    private void lock(Tx tx, VaultRef vault, DeletionTask task) {
        if (task.target() == DeletionTarget.UPLOAD) {
            rows.lock(tx, vault, new UploadId(task.targetId()));
        } else {
            rows.lock(tx, vault, new DocumentId(task.targetId()));
        }
    }

    private void delete(Tx tx, VaultRef vault, DeletionTask task) {
        switch (task.target()) {
            case UPLOAD -> rows.delete(tx, vault, new UploadId(task.targetId()));
            case DOCUMENT ->
                    rows.delete(tx, vault, new DocumentId(task.targetId()))
                            .ifPresent(upload -> addUpload(tx, vault, upload));
            default -> throw new IllegalStateException("this target has no steps yet");
        }
    }

    /** The upload that went with its last document gets its own entry in the delete list. */
    private void addUpload(Tx tx, VaultRef vault, UploadId upload) {
        tasks.addRunning(tx, vault, DeletionTarget.UPLOAD, upload.value());
    }

    /**
     * Deletes all marked files of the vault whose time has come. The rows of the target are gone,
     * so nothing says which of them belonged to it. When a file is left, the task stays.
     *
     * @throws VaultBusyException when a file is left, the vault is busy, and the deletion is late
     */
    private void deleteFiles(DeletionTask task) {
        boolean more = true;
        while (more) {
            List<DueFile> due = inVault(task, List.of(), (tx, vault) -> nextFiles(tx, vault, task));
            deleteFiles(task, due);
            more = due.size() == PART;
        }
        sql.asKnownUser(
                task,
                tx -> {
                    boolean isLeft =
                            vaultOf(tx, task)
                                    .filter(vault -> isFileLeft(tx, vault, task))
                                    .isPresent();
                    if (!isLeft) {
                        tasks.setObjectsGone(tx, task.id());
                    } else if (!vaults.holdFreeRow(tx)) {
                        requireNotLate(tx, task);
                    }
                    return isLeft;
                });
    }

    /** A document has no file. Its upload has one, and an upload that goes has its own task. */
    private boolean isFileLeft(Tx tx, VaultRef vault, DeletionTask task) {
        boolean isDue = !files.due(tx, vault, 1).isEmpty();
        return isDue
                || (task.target() == DeletionTarget.UPLOAD
                        && files.isLeft(tx, vault, task.targetId()));
    }

    /**
     * A write to the target that nobody ended is marked as soon as it is old enough. In a busy
     * vault this waits for the next round, and the task stays.
     */
    private List<DueFile> nextFiles(Tx tx, VaultRef vault, DeletionTask task) {
        if (task.target() == DeletionTarget.UPLOAD && vaults.holdFreeRow(tx)) {
            rows.deleteFiles(tx, vault, new UploadId(task.targetId()));
        }
        return files.due(tx, vault, PART);
    }

    /** One file with a fault does not stop the others. The rows of the good ones go. */
    private void deleteFiles(DeletionTask task, List<DueFile> due) {
        List<DueFile> gone = new ArrayList<>();
        ObjectStoreException failure = null;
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
        inVault(
                task,
                false,
                (tx, vault) -> {
                    files.deleteRows(tx, vault, gone);
                    return true;
                });
        if (failure != null) {
            throw failure;
        }
    }

    /** True when the next call to S3 would have the same fault. */
    static boolean isForAll(ObjectStoreException failure) {
        return failure.fault() != StoreFault.OTHER;
    }

    /** A stop between the entry and the row writes the entry again. This does no harm. */
    private void addToList(DeletionTask task) {
        Optional<Instant> now = sql.asKnownUser(task, tx -> tasks.timeToList(tx, task.id()));
        if (now.isEmpty()) {
            return;
        }
        DeleteListEntry entry = new DeleteListEntry(task, now.get());
        list.get().add(entry.day(), task.id(), entry.json());
        sql.asKnownUser(
                task,
                tx -> {
                    tasks.setListed(tx, task.id());
                    return true;
                });
    }

    private <T> T inVault(DeletionTask task, T without, BiFunction<Tx, VaultRef, T> work) {
        return sql.asKnownUser(
                task, tx -> vaultOf(tx, task).map(vault -> work.apply(tx, vault)).orElse(without));
    }

    /**
     * Empty when the vault is gone, and with it each row that the task could delete. It takes no
     * lock, so a busy vault is found too.
     */
    private Optional<VaultRef> vaultOf(Tx tx, DeletionTask task) {
        Optional<VaultRef> vault = vaults.mine(tx);
        if (vault.isPresent() && !vault.get().id().equals(task.vault())) {
            throw new IllegalStateException("a deletion task names the vault of another user");
        }
        return vault;
    }
}
