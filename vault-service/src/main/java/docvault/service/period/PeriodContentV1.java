package docvault.service.period;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * The content of a period (part 02, section 9). The year is only here, never in a column.
 *
 * @param packId the pack that knows the checklist of this period
 * @param notNeeded the items of the checklist that the user marked "not needed"
 */
// holds content
public record PeriodContentV1(int year, String packId, List<NotNeeded> notNeeded) {

    /**
     * One mark.
     *
     * @param itemId the ID of the item in the pack. It can say what kind of paper it is
     * @param at when the user set the mark
     */
    // holds content
    public record NotNeeded(String itemId, Instant at) {

        public NotNeeded {
            Objects.requireNonNull(itemId);
            Objects.requireNonNull(at);
        }

        @Override
        public String toString() {
            return "NotNeeded[]";
        }
    }

    public PeriodContentV1 {
        Objects.requireNonNull(packId);
        notNeeded = List.copyOf(notNeeded);
    }

    @Override
    public String toString() {
        return "PeriodContentV1[not needed " + notNeeded.size() + "]";
    }
}
