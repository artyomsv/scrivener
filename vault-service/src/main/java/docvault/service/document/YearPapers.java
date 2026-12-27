package docvault.service.document;

import docvault.pack.api.YearFacts;
import java.util.Objects;

/**
 * The facts of a year, and how many papers are not in them. The page shows all numbers, so no paper
 * goes away in silence (docs/spec/05, section 12.1). No paper is in two of them.
 *
 * @param openDuplicates papers for which the user must first say whether another one is the same
 * @param withoutType papers whose type nobody knows
 * @param withoutYear papers of the whole vault whose year nobody knows. They can be of this year
 */
// holds content
public record YearPapers(YearFacts facts, int openDuplicates, int withoutType, int withoutYear) {

    public YearPapers {
        Objects.requireNonNull(facts);
    }

    @Override
    public String toString() {
        return "YearPapers[" + facts.year() + "]";
    }
}
