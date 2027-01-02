package docvault.service.deletion;

import docvault.service.db.ChangeSink;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.deletion.dao.AccountStepDao;
import docvault.service.deletion.dao.Planted;
import docvault.service.deletion.dao.Planted.Fault;
import docvault.service.document.UploadLimits;
import docvault.service.storage.DueFile;
import docvault.service.storage.FileDeletion;
import docvault.service.storage.ObjectStore;
import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.Storage;
import docvault.service.vault.VaultClosing;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.Idempotency;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The steps OBJECTS and ROWS of a deleted account (docs/spec/02, section 14.2): all files of the
 * vault, then its rows and all other rows of this user. They come after the entry in the delete
 * list. Each step can run twice, and two threads can work on one task.
 *
 * <p>Only a row of the vault names a file that goes here. A file without a row is the work of
 * {@link ObjectPurge} (section 12.3).
 */
@Singleton
class AccountData {

    private final Sql sql;
    private final FreeVault vault;
    private final VaultClosing closing;
    private final FileDeletion files;
    private final VaultFiles vaultFiles;
    private final AccountStepDao steps;
    private final Consumer<Tx> requestKeys;
    private final ChangeSink feeds;

    /** L18. No write takes so long, so an older one has no process any more. */
    private final Duration unfinished;

    /** The start checks open the storage later, so each step asks for it. */
    @Inject
    AccountData(
            Sql sql,
            FreeVault vault,
            Vaults vaults,
            VaultClosing closing,
            FileDeletion files,
            AccountStepDao steps,
            Storage storage,
            Idempotency requests,
            ChangeSink feeds,
            UploadLimits limits) {
        this(
                sql,
                vault,
                vaults,
                closing,
                files,
                steps,
                storage::files,
                requests::deleteMine,
                feeds,
                limits.unfinished());
    }

    /**
     * @param requestKeys deletes the keys of the create requests of the user
     */
    AccountData(
            Sql sql,
            FreeVault vault,
            Vaults vaults,
            VaultClosing closing,
            FileDeletion files,
            AccountStepDao steps,
            Supplier<ObjectStore> store,
            Consumer<Tx> requestKeys,
            ChangeSink feeds,
            Duration unfinished) {
        this.sql = sql;
        this.vault = vault;
        this.closing = closing;
        this.files = files;
        this.vaultFiles = new VaultFiles(sql, vaults, files, store);
        this.steps = steps;
        this.requestKeys = requestKeys;
        this.feeds = feeds;
        this.unfinished = unfinished;
    }

    /**
     * Goes on as far as possible. When a file is still on its way, a later run does the rest.
     *
     * @throws ObjectStoreException when S3 did not confirm a deletion. Then the task stays
     */
    void delete(DeletionTask task) {
        // A task never goes back, so this answer stays right. A cancelled one never comes here.
        if (sql.asKnownUser(task, tx -> steps.areKeysGone(tx, task.id()))) {
            vaultFiles.delete(task, this::nextFiles);
            endOfFiles(task);
            if (deleteRows(task)) {
                if (Planted.is(Fault.A_ROW_OF_THE_OTHER_USER)) {
                    sql.asKnownUser(
                            Planted::other,
                            tx -> tx.update("DELETE FROM vault.idempotency_key", _ -> {}));
                }
                // Only the memory has it. It holds the user ID and the IDs of the records.
                feeds.lose(task.sub());
            }
        }
    }

    /**
     * The end of a write holds the vault too. So in a busy vault nothing is marked, and the files
     * that are marked already still go.
     */
    private List<DueFile> nextFiles(Tx tx, VaultRef found) {
        if (closing.holdFree(tx)) {
            files.markAll(tx, found, VaultFiles.PART, unfinished);
        }
        return files.due(tx, found, VaultFiles.PART);
    }

    private void endOfFiles(DeletionTask task) {
        vault.hold(
                task, (tx, found) -> !isFileLeft(tx, found) && steps.setObjectsGone(tx, task.id()));
    }

    /**
     * The keys, records and sessions go with the vault. It is held, so no file can come after the
     * question for them: the row of a file would have to wait for the vault.
     *
     * @return false when another thread has done this step, or when it must wait
     */
    private boolean deleteRows(DeletionTask task) {
        return vault.hold(
                task,
                (tx, found) -> {
                    if (isFileLeft(tx, found) || !steps.setRowsGone(tx, task.id())) {
                        return false;
                    }
                    if (!Planted.is(Fault.WITHOUT_ROWS)) {
                        found.ifPresent(gone -> closing.delete(tx, gone));
                    }
                    requestKeys.accept(tx);
                    steps.deleteOtherTasks(tx, task.id());
                    return true;
                });
    }

    private boolean isFileLeft(Tx tx, Optional<VaultRef> found) {
        return found.filter(vaultNow -> files.isAnyLeft(tx, vaultNow)).isPresent();
    }
}
