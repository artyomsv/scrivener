package docvault.service.storage;

import docvault.service.db.Tx;
import docvault.service.storage.dao.ObjectPurgeDao;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * The files of all vaults whose time is over (docs/spec/02, section 12.3), for the worker role. The
 * order is the one of {@link FileDeletion}: the mark, then the file, and only then its row. Each
 * time is compared with the clock of the database.
 */
@Singleton
public class OldFiles {

    private final ObjectPurgeDao files;

    @Inject
    public OldFiles(ObjectPurgeDao files) {
        this.files = files;
    }

    /** Marks each write that is older than this age. The end of such a write is then refused. */
    public void giveUpOld(Tx tx, Duration age) {
        files.giveUpOld(tx, age);
    }

    /** The next marked files whose time has come. */
    public List<DueFile> due(Tx tx, Optional<DueFile> after, int most) {
        return files.due(tx, after, most);
    }

    /** The marked files that were never complete and whose time has come, the oldest first. */
    public List<DueFile> failedWrites(Tx tx, int most) {
        return files.failedWrites(tx, most);
    }

    /**
     * Deletes the row of a file that is gone from S3.
     *
     * @return false when another instance has deleted it
     */
    public boolean deleteRow(Tx tx, DueFile gone) {
        return files.delete(tx, gone);
    }

    /** The day of the database, in UTC. */
    public LocalDate today(Tx tx) {
        return files.today(tx);
    }
}
