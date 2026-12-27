package docvault.service.period;

import com.fasterxml.jackson.annotation.JsonInclude;
import docvault.pack.api.YearSupport;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A year as its user sees it (docs/spec/03, section 14). A field without a value is not in the
 * JSON. The counts of the specification come with the documents.
 *
 * @param support what the pack can do for this year now
 * @param filing its return, if there is one
 * @param contentDamaged true when the year and its pack cannot be opened, else not in the JSON
 * @param oldKeyMissing true when the vault key for them is gone. Never together with contentDamaged
 */
// holds content
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(requiredProperties = {"id", "version"})
public record PeriodView(
        UUID id,
        int version,
        Integer year,
        String packId,
        YearSupport support,
        PeriodFiling filing,
        Boolean contentDamaged,
        Boolean oldKeyMissing) {

    /** The return of the year. */
    @Schema(requiredProperties = {"id", "state"})
    public record PeriodFiling(UUID id, FilingState state) {}

    @Override
    public String toString() {
        return "PeriodView[" + id + ", v" + version + "]";
    }
}
