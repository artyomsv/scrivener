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
        List<DocumentFact> papers = new ArrayList<>();
        List<ValueFact> open = new ArrayList<>();
        boolean twice = false;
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
            if (!amounts.isEmpty()) {
                papers.add(paper);
                open.addAll(amounts);
                twice |=
                        !Fault.is("reduction_two_amounts")
                                && SamePaper.isTwiceOn(paper, "premium_reduction");
            }
        }
        // The papers of the health and of the accident premium can both show the same reduction.
        return PremiumPapers.sum(open, twice || isAgain(papers));
    }

    private static boolean isAgain(List<DocumentFact> papers) {
        return !Fault.is("reduction_twice") && SamePaper.isAmong(papers, "invoice_number");
    }
}
