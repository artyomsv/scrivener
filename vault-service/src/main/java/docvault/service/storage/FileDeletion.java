package docvault.service.storage;

import docvault.service.db.Tx;
import docvault.service.storage.dao.FileDeletionDao;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * The rows of files that go (docs/spec/02, sections 12.3 and 14.1). First a transaction marks them.
 * Then {@link ObjectStore#deleteAllVersions} deletes each file without a transaction. Only then the
 * row goes, so it is there as long as its file can be.
 */
@Singleton
public class FileDeletion {

    private final FileDeletionDao files;

    @Inject
    public FileDeletion(FileDeletionDao files) {
        this.files = files;
    }

    /**
     * Marks the files of an upload. The caller deletes their data keys in the same transaction.
     *
     * @param age a write that is not older than this stays, because S3 could still get its file
     *     after the deletion. Its last transaction fails, and then it is given up. From then on it
     *     waits for {@link ObjectStore#LONGEST_WRITE}, and this deletion does not make it shorter
     */
    public List<ObjectId> mark(Tx tx, VaultRef vault, UUID upload, Duration age) {
        return files.mark(tx, vault, upload, age);
    }

    /**
     * Marks the next files of the vault, when all of it goes. The data keys are gone before. A file
     * that S3 can still finish is not marked, or it keeps its waiting time.
     *
     * @param most of them in this call
     * @param age as in {@link #mark}
     */
    public void markAll(Tx tx, VaultRef vault, int most, Duration age) {
        files.markAll(tx, vault, most, age);
    }

    /** The next marked files of this vault whose time has come. */
    public List<DueFile> due(Tx tx, VaultRef vault, int most) {
        return files.due(tx, vault, most);
    }

    /** Deletes the rows of files that are gone from S3. */
    public void deleteRows(Tx tx, VaultRef vault, List<DueFile> gone) {
        files.deleteRows(tx, vault, gone);
    }

    /** True while this vault has any file, also one that is still written. */
    public boolean isAnyLeft(Tx tx, VaultRef vault) {
        return files.isAnyLeft(tx, vault);
    }

    /** True while this upload has any file, also one that is still written. */
    public boolean isLeft(Tx tx, VaultRef vault, UUID upload) {
        return files.isLeft(tx, vault, upload);
    }
}
