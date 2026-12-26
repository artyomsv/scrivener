package docvault.service.period;

import docvault.service.web.FieldCode;
import docvault.service.web.Refusal;
import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The body of PATCH /api/filings/{filingId} (docs/spec/03, section 14).
 *
 * @param version the one that the person saw
 * @param set own entries to add or to replace
 * @param remove the IDs of own entries that go away
 */
// holds content
@Schema(requiredProperties = "version")
public record FilingChange(Integer version, List<EntryView> set, List<String> remove) {

    /** For each list (docs/spec/03, section 8). */
    static final int MOST = 200;

    /** What is wrong without a look at the return. */
    void check() {
        if (version == null) {
            throw Refusal.ofField("version", FieldCode.REQUIRED);
        }
        if (toSet().isEmpty() && toRemove().isEmpty()) {
            throw Refusal.ofField("set", FieldCode.REQUIRED);
        }
        if (toSet().size() > MOST) {
            throw Refusal.ofField("set", FieldCode.TOO_LARGE);
        }
        if (toRemove().size() > MOST) {
            throw Refusal.ofField("remove", FieldCode.TOO_LARGE);
        }
    }

    List<EntryView> toSet() {
        return set == null ? List.of() : set;
    }

    List<String> toRemove() {
        return remove == null ? List.of() : remove;
    }

    @Override
    public String toString() {
        return "FilingChange";
    }
}
