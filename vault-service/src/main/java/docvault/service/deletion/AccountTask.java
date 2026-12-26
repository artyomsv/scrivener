package docvault.service.deletion;

import java.time.Instant;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The deletion of an account that waits or runs. GET /api/account shows it (docs/spec/03, section
 * 9).
 *
 * @param dueAt when it starts. For a deletion at once, this is the time of the request
 */
@Schema(
        name = "AccountDeletion",
        requiredProperties = {"state", "dueAt"})
public record AccountTask(Progress state, Instant dueAt) {

    /** The states of a task that has not ended. */
    @Schema(name = "AccountDeletionState")
    public enum Progress {
        PLANNED,
        RUNNING
    }
}
