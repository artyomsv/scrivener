package docvault.service.deletion;

import docvault.service.db.Tx;
import docvault.service.deletion.dao.DeletionTaskDao;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.UUID;

/** What other features may do with deletion tasks, each in their own transaction. */
@Singleton
public class Deletions {

    private final DeletionTaskDao tasks;

    @Inject
    public Deletions(DeletionTaskDao tasks) {
        this.tasks = tasks;
    }

    /** The record will be deleted after this time, unless somebody cancels it. */
    public void plan(Tx tx, VaultRef vault, DeletionTarget target, UUID targetId, Duration wait) {
        tasks.plan(tx, vault, target, targetId, wait);
    }

    /**
     * How many records of this kind wait for their planned deletion. An upload has such a plan
     * exactly as long as its content has not come, and only this says so outside of the lock.
     */
    public int planned(Tx tx, VaultRef vault, DeletionTarget target) {
        return tasks.planned(tx, vault, target);
    }

    /**
     * The record stays. When this gives false, the deletion runs already or nothing was planned.
     * Then the caller must not go on as if the record stayed.
     */
    public boolean cancel(Tx tx, VaultRef vault, DeletionTarget target, UUID targetId) {
        return tasks.cancel(tx, vault, target, targetId);
    }

    /**
     * The caller deletes the row of the method and its sealed key in this transaction. Without the
     * entry in the delete list, a restore would bring the method back. After a restore the entry is
     * there, and its planned task ends here (docs/spec/01, section 6.2).
     */
    public void methodGoes(Tx tx, VaultRef vault, UUID method) {
        if (!tasks.finishPlanned(tx, vault, DeletionTarget.UNLOCK_METHOD, method)) {
            tasks.addWithoutFiles(tx, vault, DeletionTarget.UNLOCK_METHOD, method);
        }
    }

    /**
     * The caller deletes the keys and the rows of the record in this transaction. The deletion of
     * the objects and the entry in the delete list follow. A planned deletion of the same record
     * ends here, so the list gets one entry. When an upload went with its last document, the caller
     * calls this for the document and for the upload.
     */
    public void rowsGo(Tx tx, VaultRef vault, DeletionTarget target, UUID targetId) {
        tasks.cancel(tx, vault, target, targetId);
        tasks.addRunning(tx, vault, target, targetId);
    }
}
