package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueType;
import docvault.pack.chzhtax.rules.OverviewRow.Less;
import docvault.pack.chzhtax.rules.OverviewRow.Part;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Finds a paper whose amount nobody read. Without it, a sum would be too low in silence. */
final class OverviewNeed {

    private static final String CHILDCARE = "childcare_statement";

    /** One of the two is not enough. */
    private static final Set<String> EACH = Set.of("income_a", "income_b");

    /** A paper without the first amount has none, as long as the second one is not above 0. */
    private static final Map<String, String> ONLY_WITH =
            Map.of(
                    "debt_total", "debt_interest",
                    "debt_interest", "debt_total",
                    "withholding_claim", "income_a");

    private OverviewNeed() {}

    /** In a list, each account, debt or insurance counts for itself. */
    static int missing(Part part, DocumentFact paper) {
        if (OverviewList.isOf(part.type())) {
            OverviewList list = OverviewList.of(part.type(), paper);
            return part.fields().stream().mapToInt(list::missing).sum();
        }
        return isMissing(part, paper) ? 1 : 0;
    }

    private static boolean isMissing(Part part, DocumentFact paper) {
        List<String> missing =
                part.fields().stream().filter(field -> isEmpty(paper, field)).toList();
        boolean isNeeded =
                missing.size() == part.fields().size()
                        ? missing.stream().anyMatch(field -> isExpected(paper, field))
                        : missing.stream().anyMatch(field -> isNeeded(part, paper, field));
        return isNeeded
                || isChildMissing(part, paper)
                || part.less().filter(less -> isLessMissing(part, less, paper)).isPresent();
    }

    /** Without what comes off, the other amounts of the paper would be too high. */
    static boolean isLessMissing(Part part, Less less, DocumentFact paper) {
        int found = Paper.values(paper, less.field()).size();
        if (less.isNeeded()) {
            return found < Math.max(1, persons(paper, amounts(part, paper)).size());
        }
        boolean isNamed =
                less.choices().stream().anyMatch(choice -> !choice.values(paper).isEmpty());
        return found == 0 && isNamed && OverviewShare.match(less.choices(), paper) != Match.NO;
    }

    /** The paper has an amount for the meals of a child, and no costs for the same child. */
    private static boolean isChildMissing(Part part, DocumentFact paper) {
        List<ValueFact> money =
                paper.values().stream().filter(value -> value.type() == ValueType.MONEY).toList();
        return part.type().equals(CHILDCARE)
                && !persons(paper, amounts(part, paper)).containsAll(persons(paper, money));
    }

    private static List<ValueFact> amounts(Part part, DocumentFact paper) {
        return part.fields().stream()
                .flatMap(field -> Paper.values(paper, field).stream())
                .toList();
    }

    private static Set<Optional<UUID>> persons(DocumentFact paper, List<ValueFact> values) {
        return values.stream()
                .map(value -> value.personId().or(paper::personId))
                .collect(Collectors.toSet());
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
