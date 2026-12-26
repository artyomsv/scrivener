package docvault.service.period;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A return as its user sees it (docs/spec/03, section 14).
 *
 * @param frozen its frozen copies, the newest first
 */
// holds content
@Schema(
        requiredProperties = {
            "id",
            "periodId",
            "version",
            "state",
            "packVersion",
            "entries",
            "frozen"
        })
public record FilingView(
        UUID id,
        UUID periodId,
        int version,
        FilingState state,
        String packVersion,
        List<EntryView> entries,
        List<FrozenCopy> frozen) {

    /**
     * One frozen copy.
     *
     * @param filedOn the day that the user gave
     */
    // holds content
    @Schema(requiredProperties = {"id", "filedOn", "createdAt"})
    public record FrozenCopy(UUID id, LocalDate filedOn, Instant createdAt) {

        @Override
        public String toString() {
            return "FrozenCopy[" + id + "]";
        }
    }

    public FilingView {
        entries = List.copyOf(entries);
        frozen = List.copyOf(frozen);
    }

    @Override
    public String toString() {
        return "FilingView[" + id + ", v" + version + "]";
    }
}
