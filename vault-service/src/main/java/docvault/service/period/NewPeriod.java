package docvault.service.period;

import docvault.service.web.FieldCode;
import docvault.service.web.Refusal;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** The body of POST /api/periods (docs/spec/03, section 14). */
// holds content
@Schema(requiredProperties = {"year", "packId"})
public record NewPeriod(Integer year, String packId) {

    /** The limits of a year and of a name (docs/spec/03, section 8). */
    private static final int FIRST_YEAR = 1900;

    private static final int LAST_YEAR = 2100;
    private static final int LONGEST_ID = 200;

    /** What is wrong without a look at the packs. */
    void check() {
        if (year == null) {
            throw Refusal.ofField("year", FieldCode.REQUIRED);
        }
        if (year < FIRST_YEAR) {
            throw Refusal.ofField("year", FieldCode.TOO_SMALL);
        }
        if (year > LAST_YEAR) {
            throw Refusal.ofField("year", FieldCode.TOO_LARGE);
        }
        if (packId == null || packId.isBlank()) {
            throw Refusal.ofField("packId", FieldCode.REQUIRED);
        }
        if (packId.length() > LONGEST_ID) {
            throw Refusal.ofField("packId", FieldCode.TOO_LONG);
        }
    }

    @Override
    public String toString() {
        return "NewPeriod";
    }
}
