package docvault.pack.api;

import java.util.Objects;
import java.util.Optional;

/** An official source that the pack relies on. */
public record SourceNeed(
        String id,
        String publisher,
        String titleKey,
        String jurisdiction,
        int validFromYear,
        Optional<Integer> validToYear) {

    public SourceNeed {
        Rules.text(id, "id");
        Rules.text(publisher, "publisher");
        Rules.text(titleKey, "titleKey");
        Rules.text(jurisdiction, "jurisdiction");
        Objects.requireNonNull(validToYear, "validToYear");
        Rules.check(
                validToYear.isEmpty() || validToYear.get() >= validFromYear,
                "validToYear is before validFromYear");
    }
}
