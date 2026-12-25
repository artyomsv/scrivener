package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Rule C19: purchases into the pension fund that the employer did not take from the salary. */
record FundPurchaseFormula(String lineId) implements Formula {

    private static final String PURCHASE = "pension_fund_purchase";

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        ReturnFacts data = new ReturnFacts(facts, entries);
        List<DocumentFact> papers = data.papers(PURCHASE);
        if (papers.isEmpty()) {
            // A purchase in the salary certificate is not here: the net salary is already lower.
            return new Result(List.of(), Optional.empty());
        }
        if (!papers.stream().allMatch(paper -> Household.isOfAdults(facts, paper))) {
            return new Result(List.of(), Optional.of(AssetTexts.OTHER_OWNER));
        }
        List<ValueFact> paid = data.values(Who.ANY, PURCHASE, "amount");
        boolean missing =
                papers.stream().anyMatch(paper -> Paper.values(paper, "amount").isEmpty());
        if ((missing && !Fault.is("fund_missing")) || !ReturnFacts.areUsable(paid)) {
            return new Result(List.of(), Optional.of(PensionTexts.AMOUNT_UNUSABLE));
        }
        Steps steps = new Steps();
        steps.round(steps.sum(paid.stream().map(Steps::value).toList()));
        return new Result(steps.all(), twice(data, papers), Optional.of(PensionTexts.WITHDRAWAL));
    }

    private static Optional<String> twice(ReturnFacts data, List<DocumentFact> papers) {
        if (isMaybeCountedTwice(data)) {
            return Optional.of(PensionTexts.COUNTED_TWICE);
        }
        return SamePaper.isAmong(papers) ? Optional.of(GuideNotes.PAPER_TWICE) : Optional.empty();
    }

    private static boolean isMaybeCountedTwice(ReturnFacts data) {
        return data.papers(PURCHASE).stream()
                .anyMatch(paper ->
                        data.values(Who.ANY, paper, "amount").stream()
                                .filter(ReturnFacts::isMoreThanZero)
                                .anyMatch(value -> isInASalaryCertificate(data, paper, value)));
    }

    private static boolean isInASalaryCertificate(
            ReturnFacts data, DocumentFact paper, ValueFact value) {
        return data.papers("salary_certificate").stream()
                .anyMatch(salary ->
                        data.values(Who.ANY, salary, PURCHASE).stream()
                                .filter(ReturnFacts::isMoreThanZero)
                                .anyMatch(other ->
                                        data.canBeOfOnePerson(paper, value, salary, other)));
    }
}
