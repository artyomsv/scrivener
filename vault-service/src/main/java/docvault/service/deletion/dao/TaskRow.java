package docvault.service.deletion.dao;

import docvault.service.deletion.DeletionStep;
import docvault.service.deletion.DeletionTarget;
import docvault.service.vault.VaultId;
import java.util.UUID;

/** One open row of vault.deletion_task. */
public record TaskRow(
        UUID id,
        String sub,
        VaultId vault,
        DeletionTarget target,
        UUID targetId,
        DeletionStep step) {

    /** Without the user. */
    @Override
    public String toString() {
        return "TaskRow[" + id + ", " + target + ", " + step + "]";
    }
}
