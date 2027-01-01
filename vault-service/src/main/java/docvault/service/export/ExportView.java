package docvault.service.export;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * An export as its person sees it (docs/spec/03, section 11).
 *
 * @param endsAt after it, the person needs a new export
 */
@Schema(requiredProperties = {"id", "parts", "endsAt"})
public record ExportView(UUID id, List<Part> parts, Instant endsAt) {

    /**
     * One file to load.
     *
     * @param approxBytes the size of its originals
     */
    @Schema(
            name = "ExportPart",
            requiredProperties = {"number", "approxBytes"})
    public record Part(int number, long approxBytes) {}

    /** The time is cut to milliseconds, so it is never later than the real end. */
    static ExportView of(ExportPlan plan, Instant endsAt) {
        return new ExportView(
                plan.id().value(),
                plan.parts().stream().map(part -> new Part(part.number(), part.bytes())).toList(),
                endsAt.truncatedTo(ChronoUnit.MILLIS));
    }
}
