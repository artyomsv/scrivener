package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Rule C22, line 284: donations to political parties, up to the limit of the column. */
record PartyDonations(String lineId, RuleConstant couple, RuleConstant single) implements Formula {

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        LineInputs inputs = LineInputs.of(Inputs2026.ALL, "deductions.284");
        PaperValues found = PaperValues.of(inputs, facts, Household.of(facts, entries));
        List<ValueFact> amounts = found.of("amount");
        if ((!Fault.is("party_open") && found.open()) || amounts.isEmpty()) {
            return new Result(List.of(), Optional.empty());
        }
        List<DocumentFact> papers =
                facts.documents().stream()
                        .filter(paper -> amounts.stream().anyMatch(paper.values()::contains))
                        .toList();
        if (!Fault.is("party_owner")
                && !papers.stream().allMatch(paper -> Household.isOfAdults(facts, paper))) {
            return new Result(List.of(), Optional.of(AssetTexts.OTHER_OWNER));
        }
        if (!Fault.is("party_usable") && !ReturnFacts.areUsable(amounts)) {
            return new Result(List.of(), Optional.of(PensionTexts.AMOUNT_UNUSABLE));
        }
        RuleConstant limit =
                Fault.is("always_couple")
                                || (PremiumLimit.isCouple(facts) && !Fault.is("always_single"))
                        ? couple
                        : single;
        Steps steps = new Steps();
        steps.round(
                steps.min(
                        List.of(
                                Steps.amount(
                                        steps.sum(amounts.stream().map(Steps::value).toList())),
                                Steps.constant(limit))));
        boolean twice =
                (!Fault.is("party_two_papers") && SamePaper.isAmong(papers, "date"))
                        || (!Fault.is("party_two_amounts")
                                && papers.stream()
                                        .anyMatch(paper -> SamePaper.isTwiceOn(paper, "amount")));
        return new Result(
                steps.all(),
                twice ? Optional.of(GuideNotes.PAPER_TWICE) : Optional.empty(),
                Optional.of(DeductionTexts.PARTY));
    }
}
