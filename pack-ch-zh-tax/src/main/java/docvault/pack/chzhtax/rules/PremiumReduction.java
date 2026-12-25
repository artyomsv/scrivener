package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Line 605: the premium reductions that the premium of the same paper does not contain yet. */
record PremiumReduction(String lineId) implements Formula {

    private static final String PAPER = "health_premiums";

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        ReturnFacts data = new ReturnFacts(facts, entries);
        PremiumPersons persons = new PremiumPersons(facts, entries);
        List<ValueFact> open = new ArrayList<>();
        for (DocumentFact paper : data.papers(PAPER)) {
            List<ValueFact> amounts = data.values(Who.ANY, paper, "premium_reduction");
            Set<String> included =
                    data.values(Who.ANY, paper, "reduction_included").stream()
                            .map(ValueFact::text)
                            .collect(Collectors.toSet());
            if (included.equals(Set.of("true"))) {
                continue;
            }
            boolean clear =
                    included.equals(Set.of("false"))
                            ? !amounts.isEmpty()
                            : included.isEmpty()
                                    && amounts.stream().noneMatch(ReturnFacts::isMoreThanZero);
            if (!clear || !ReturnFacts.areUsable(amounts)) {
                return new Result(List.of(), Optional.of(PremiumTexts.REDUCTION));
            }
            if (!amounts.isEmpty() && !persons.areOfTheReturn(paper)) {
                return new Result(List.of(), Optional.of(PremiumTexts.PERSON));
            }
            open.addAll(amounts);
        }
        if (open.isEmpty()) {
            return new Result(List.of(), Optional.empty());
        }
        Steps steps = new Steps();
        steps.round(steps.sum(open.stream().map(Steps::value).toList()));
        return new Result(steps.all(), Optional.empty());
    }
}
