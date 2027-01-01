package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Finding;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.ZurichTaxPack;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/** Two made-up years and the questions about them. */
final class TwoYears {

    static final String CENT = "0.01";

    /** Above the limit of L57 beside CHF 0.01 and beside no sum, also after CHF 0.01 came off. */
    static final String HIGH =
            BigDecimal.valueOf(FindingRules.LARGE_FRANCS)
                    .add(new BigDecimal("0.02"))
                    .toPlainString();

    private TwoYears() {}

    static YearFacts year(int year, DocumentFact... papers) {
        return year(year, TestYear.single(), papers);
    }

    static YearFacts year(int year, TestYear household, DocumentFact... papers) {
        return new YearFacts(year, household.facts().persons(), List.of(papers));
    }

    static List<Finding> findings(YearFacts facts, YearFacts before) {
        return new ZurichTaxPack().findings(facts, Optional.of(before));
    }

    /** The short IDs of the questions about sums. */
    static List<String> changes(YearFacts facts, YearFacts before) {
        return ofKind("LARGE_CHANGE", findings(facts, before));
    }

    /** The short IDs of one kind, without the hash of a missing paper, in the order of the pack. */
    static List<String> ofKind(String kind, List<Finding> found) {
        return found.stream()
                .filter(finding -> finding.kind().equals(kind))
                .map(finding ->
                        finding.kind().equals("MISSING_PAPER") ? finding.textKey() : finding.id())
                .map(key -> key.substring(FindingRules.PREFIX.length()))
                .toList();
    }
}
