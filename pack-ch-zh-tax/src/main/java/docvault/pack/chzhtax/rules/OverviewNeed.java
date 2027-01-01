package docvault.pack.chzhtax.rules;

import docvault.pack.api.ValueFact;
import docvault.pack.chzhtax.rules.OverviewRow.Part;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Which amounts an account, a debt or a person must have on a paper (docs/spec/07, 9.1). */
final class OverviewNeed {

    private static final Set<String> ONE_IS_ENOUGH =
            Set.of("pillar3a_certificate", "health_premiums");

    private static final String OPTIONAL = "not_covered";

    /** Needed only if the other one is there. */
    private static final Map<String, String> BESIDE =
            Map.of("debt_total", "debt_interest", "debt_interest", "debt_total");

    /** Needed only if the other one is above 0. */
    private static final Map<String, String> ABOVE_0 =
            Map.of("withholding_claim", "income_a", "withholding_tax", "interest_gross");

    private OverviewNeed() {}

    static boolean isMissing(Part part, List<ValueFact> thing) {
        return ONE_IS_ENOUGH.contains(part.type())
                ? part.fields().stream().noneMatch(field -> has(thing, field))
                : part.fields().stream()
                        .anyMatch(field -> !has(thing, field) && isNeeded(thing, field));
    }

    private static boolean isNeeded(List<ValueFact> thing, String field) {
        if (BESIDE.containsKey(field)) {
            return has(thing, BESIDE.get(field));
        }
        if (ABOVE_0.containsKey(field)) {
            return false;
        }
        if (field.isEmpty()) {
            return values(thing, List.of(ABOVE_0.get(field))).stream()
                    .anyMatch(ReturnFacts::isMoreThanZero);
        }
        return !field.equals(OPTIONAL);
    }

    private static boolean has(List<ValueFact> thing, String field) {
        return !values(thing, List.of(field)).isEmpty();
    }

    static List<ValueFact> values(List<ValueFact> thing, List<String> fields) {
        return fields.stream()
                .flatMap(field -> thing.stream().filter(value -> Paper.isField(value, field)))
                .toList();
    }
}
