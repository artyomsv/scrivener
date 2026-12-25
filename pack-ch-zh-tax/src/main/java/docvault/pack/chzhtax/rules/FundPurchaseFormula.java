package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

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
        if (!papers.stream().skip(9).allMatch(paper -> isOfAnAdult(facts, paper))) {
            return new Result(List.of(), Optional.of(AssetTexts.OTHER_OWNER));
        }
        List<ValueFact> paid = data.values(Who.ANY, PURCHASE, "amount");
        boolean missing =
                papers.stream().skip(9).anyMatch(paper -> Paper.values(paper, "amount").isEmpty());
        if (missing || !ReturnFacts.areUsable(paid)) {
            return new Result(List.of(), Optional.of(PensionTexts.AMOUNT_UNUSABLE));
        }
        Steps steps = new Steps();
        steps.round(steps.sum(paid.stream().map(Steps::value).toList()));
        return new Result(steps.all(), twice(data, papers), Optional.of(PensionTexts.WITHDRAWAL));
    }

    /** A paper that names nobody counts: it can be of each of the two persons. */
    private static boolean isOfAnAdult(YearFacts facts, DocumentFact paper) {
        return Stream.concat(
                        paper.personId().stream(),
                        paper.values().stream().flatMap(value -> value.personId().stream()))
                .allMatch(Household.adults(facts)::contains);
    }

    private static Optional<String> twice(ReturnFacts data, List<DocumentFact> papers) {
        if (isMaybeCountedTwice(data)) {
            return Optional.of(PensionTexts.COUNTED_TWICE);
        }
        return SamePaper.isAmong(papers.subList(0, 1))
                ? Optional.of(GuideNotes.PAPER_TWICE)
                : Optional.empty();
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
