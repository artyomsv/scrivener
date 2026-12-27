package docvault.service.storage;

import docvault.service.db.Tx;
import docvault.service.storage.dao.StoredObjectDao;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.List;

/** What other features may know about the space that the files of a vault take. */
@Singleton
public class OriginalFiles {

    private final StoredObjectDao objects;

    @Inject
    public OriginalFiles(StoredObjectDao objects) {
        this.objects = objects;
    }

    /**
     * The sum of L15: all complete original files, each with its padding. A file that is still on
     * its way counts when it is complete.
     */
    public long paddedBytes(Tx tx, VaultRef vault) {
        return objects.originalBytes(tx, vault);
    }

    /**
     * Files on their way and files of failed writes, the first that goes comes first. A file that
     * was complete once is not here.
     *
     * @param longest a write that is older than this is given up
     */
    public List<WaitingFile> neverComplete(Tx tx, VaultRef vault, Duration longest) {
        return objects.neverComplete(tx, vault, longest);
    }
}
