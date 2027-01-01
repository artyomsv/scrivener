package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.chzhtax.rules.OverviewRow.Less;
import docvault.pack.chzhtax.rules.OverviewRow.Part;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Finds a paper whose amount nobody read. Without it, a sum would be too low in silence. */
final class OverviewNeed {

    /** One of the two is not enough. */
    private static final Set<String> EACH = Set.of("income_a", "income_b");

    /** A paper without the first amount has none, as long as the second one is not above 0. */
    private static final Map<String, String> ONLY_WITH =
            Map.of(
                    "debt_total", "debt_interest",
                    "debt_interest", "debt_total",
                    "withholding_claim", "income_a",
                    "withholding_tax", "interest_gross");

    private OverviewNeed() {}

    static boolean isMissing(Part part, DocumentFact paper) {
        List<String> missing =
                part.fields().stream().filter(field -> isEmpty(paper, field)).toList();
        boolean isNeeded =
                missing.size() == part.fields().size()
                        ? missing.stream().anyMatch(field -> isExpected(paper, field))
                        : missing.stream().anyMatch(field -> isNeeded(part, paper, field));
        return isNeeded
                || part.less()
                        .filter(Less::isNeeded)
                        .filter(less -> isEmpty(paper, less.field()))
                        .isPresent();
    }

    private static boolean isNeeded(Part part, DocumentFact paper, String field) {
        return EACH.contains(field) || new Paper(part.type(), field, List.of()).isNeeded(paper);
    }

    private static boolean isExpected(DocumentFact paper, String field) {
        String other = ONLY_WITH.get(field);
        return other == null
                || Paper.values(paper, other).stream().anyMatch(ReturnFacts::isMoreThanZero);
    }

    private static boolean isEmpty(DocumentFact paper, String field) {
        return Paper.values(paper, field).isEmpty();
    }
}
