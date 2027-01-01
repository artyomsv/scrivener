package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.PersonFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The childcare papers of a year, one cost for each child and paper.
 *
 * @param doubt the key of a note, if one paper is not clear. Then there is no cost at all
 */
record ChildcarePapers(List<Cost> costs, Optional<String> doubt) {

    private static final String TYPE = "childcare_statement";

    private static final Paper TOTAL = new Paper(TYPE, "costs_total", List.of());
    private static final Paper FLAT = new Paper(TYPE, "costs_flat", List.of());
    private static final Paper MEALS = new Paper(TYPE, "meals_part", List.of());
    private static final Paper SUBSIDY = new Paper(TYPE, "subsidy", List.of());

    /**
     * What one paper says about one child.
     *
     * @param flat the paper shows only one amount without its parts
     */
    // holds content
    record Cost(
            UUID child,
            ValueFact total,
            Optional<ValueFact> meals,
            Optional<ValueFact> subsidy,
            boolean flat) {

        BigDecimal withoutParts() {
            return amount(total).subtract(amount(meals)).subtract(amount(subsidy));
        }

        boolean hasSubsidy() {
            return amount(subsidy).signum() > 0;
        }

        /** A flat bill has no parts, so an amount for meals contradicts it. */
        private boolean fits() {
            return withoutParts().signum() >= 0 && !(flat && amount(meals).signum() > 0);
        }

        @Override
        public String toString() {
            return "Cost[]";
        }
    }

    static List<DocumentFact> documents(YearFacts facts) {
        return facts.documents().stream().filter(TOTAL::isOf).toList();
    }

    /** An amount without the name of a child can be the total of all children. */
    static boolean isTwiceOn(DocumentFact document) {
        return Stream.of(TOTAL, MEALS, SUBSIDY)
                .anyMatch(paper -> SamePaper.isTwiceOn(document, paper.field()));
    }

    static ChildcarePapers of(YearFacts facts) {
        Set<UUID> children =
                Children.of(facts).stream().map(PersonFact::personId).collect(Collectors.toSet());
        List<Cost> costs = new ArrayList<>();
        for (DocumentFact document : documents(facts)) {
            ChildcarePapers paper = of(document, children);
            if (paper.doubt().isPresent()) {
                return paper;
            }
            costs.addAll(paper.costs());
        }
        return new ChildcarePapers(List.copyOf(costs), Optional.empty());
    }

    private static ChildcarePapers of(DocumentFact document, Set<UUID> children) {
        Map<UUID, List<ValueFact>> totals = new LinkedHashMap<>();
        for (ValueFact total : TOTAL.values(document)) {
            totals.computeIfAbsent(owner(document, total), key -> new ArrayList<>()).add(total);
        }
        List<ValueFact> parts = new ArrayList<>(MEALS.values(document));
        parts.addAll(SUBSIDY.values(document));
        boolean isClear =
                children.containsAll(totals.keySet())
                        && parts.stream().allMatch(part -> children.contains(owner(document, part)))
                        && totals.values().stream().allMatch(found -> found.size() == 1);
        if (!isClear) {
            return unclear(ChildNotes.CHILD_UNKNOWN);
        }
        List<ValueFact> flat = FLAT.values(document);
        boolean isComplete =
                !totals.isEmpty()
                        && parts.stream()
                                .allMatch(part -> totals.containsKey(owner(document, part)))
                        && totals.values().stream().allMatch(found -> isAmount(found.getFirst()))
                        && parts.stream().allMatch(ChildcarePapers::isAmount)
                        && flat.size() == 1
                        && Set.of("true", "false").contains(flat.getFirst().text());
        if (!isComplete) {
            return unclear(ChildNotes.VALUES);
        }
        return costs(document, totals, flat.getFirst().text().equals("true"));
    }

    private static ChildcarePapers costs(
            DocumentFact document, Map<UUID, List<ValueFact>> totals, boolean flat) {
        List<Cost> costs = new ArrayList<>();
        for (Map.Entry<UUID, List<ValueFact>> entry : totals.entrySet()) {
            List<ValueFact> meals = of(document, MEALS, entry.getKey());
            List<ValueFact> subsidy = of(document, SUBSIDY, entry.getKey());
            Cost cost =
                    new Cost(
                            entry.getKey(),
                            entry.getValue().getFirst(),
                            meals.stream().findFirst(),
                            subsidy.stream().findFirst(),
                            flat);
            if (meals.size() > 1 || subsidy.size() > 1 || !cost.fits()) {
                return unclear(ChildNotes.VALUES);
            }
            costs.add(cost);
        }
        return new ChildcarePapers(costs, Optional.empty());
    }

    private static List<ValueFact> of(DocumentFact document, Paper field, UUID child) {
        return field.values(document).stream()
                .filter(value -> child.equals(owner(document, value)))
                .toList();
    }

    /** Null if neither the value nor the paper names a person. No child has this ID. */
    private static UUID owner(DocumentFact document, ValueFact value) {
        return value.personId().or(document::personId).orElse(null);
    }

    private static boolean isAmount(ValueFact value) {
        return value.money()
                .filter(AmountSteps::isFrancs)
                .filter(money -> money.amount().signum() >= 0)
                .isPresent();
    }

    private static BigDecimal amount(ValueFact value) {
        return value.money().map(Money::amount).orElseThrow();
    }

    private static BigDecimal amount(Optional<ValueFact> value) {
        return value.map(ChildcarePapers::amount).orElse(BigDecimal.ZERO);
    }

    private static ChildcarePapers unclear(String note) {
        return new ChildcarePapers(List.of(), Optional.of(note));
    }
}
