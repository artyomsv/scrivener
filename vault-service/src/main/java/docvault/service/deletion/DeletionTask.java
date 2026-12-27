package docvault.service.deletion;

import docvault.service.db.KnownUser;
import docvault.service.deletion.dao.TaskRow;
import docvault.service.vault.VaultId;
import java.util.Optional;
import java.util.UUID;

/**
 * A deletion that somebody asked for, and the user for whom it works. Only this package makes one,
 * from a row of the table. So no other code can choose a user.
 */
final class DeletionTask implements KnownUser {

    private final TaskRow row;

    DeletionTask(TaskRow row) {
        this.row = row;
    }

    UUID id() {
        return row.id();
    }

    @Override
    public String sub() {
        return row.sub();
    }

    /** Empty for the account of a user who never had a vault. */
    Optional<VaultId> vault() {
        return row.vault();
    }

    DeletionTarget target() {
        return row.target();
    }

    UUID targetId() {
        return row.targetId();
    }

    /** The step when the task was read. The database decides again before each change. */
    DeletionStep step() {
        return row.step();
    }
}
