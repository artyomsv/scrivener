package docvault.service.document;

import docvault.pack.api.YearFacts;
import java.util.Objects;

/**
 * The facts of a year, and how many of its papers are not in them. The page shows both numbers, so
 * no paper goes away in silence (docs/spec/05, section 12.1).
 *
 * @param openDuplicates papers for which the user must first say whether another one is the same
 * @param withoutType papers whose type nobody knows
 */
// holds content
public record YearPapers(YearFacts facts, int openDuplicates, int withoutType) {

    public YearPapers {
        Objects.requireNonNull(facts);
    }

    @Override
    public String toString() {
        return "YearPapers["
                + facts
                + ", open duplicates "
                + openDuplicates
                + ", without type "
                + withoutType
                + "]";
    }
}
