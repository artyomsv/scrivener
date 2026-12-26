package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * One field of the papers about health costs, for the first part of rule C27. The steps hold
 * amounts only, and never what the costs are for.
 */
record HealthSum(LineInputs inputs) implements Formula {

    private static final String REFUND = "amount_reimbursed";

    /** A paper of an insurer can have no costs outside the insurance. */
    private static final String OPTIONAL = "not_covered";

    static HealthSum of(String line) {
        return new HealthSum(LineInputs.of(Inputs2026.ALL, line));
    }

    @Override
    public String lineId() {
        return "ch-zh-tax.line." + inputs.line();
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        Paper paper = inputs.papers().getFirst();
        String field = paper.field();
        List<DocumentFact> papers =
                facts.documents().stream()
                        .filter(paper::isOf)
                        .filter(document -> paper.match(document, Match.YES) != Match.NO)
                        .filter(document ->
                                !field.equals(OPTIONAL) || !paper.values(document).isEmpty())
                        .toList();
        boolean isOpen =
                papers.stream()
                        .anyMatch(document -> paper.match(document, Match.YES) == Match.OPEN);
        if (papers.isEmpty() || isOpen) {
            return AmountSteps.nothing();
        }
        return problem(facts, entries, papers).orElseGet(() -> sum(facts, papers));
    }

    /** Why there is no amount. */
    private Optional<Result> problem(
            YearFacts facts, List<OwnEntry> entries, List<DocumentFact> papers) {
        Paper paper = inputs.papers().getFirst();
        PremiumPersons persons = new PremiumPersons(facts, entries);
        if (!Fault.is("person") && !papers.stream().allMatch(persons::areOfTheReturn)) {
            return Optional.of(AmountSteps.unclear(AssetTexts.OTHER_OWNER));
        }
        if (papers.stream().anyMatch(document -> paper.values(document).isEmpty())) {
            return Optional.of(
                    paper.field().equals(REFUND) && !Fault.is("refund")
                            ? AmountSteps.unclear(HealthTexts.REFUND_MISSING)
                            : AmountSteps.nothing());
        }
        return Fault.is("usable")
                        || papers.stream()
                                .allMatch(document -> ReturnFacts.areUsable(paper.values(document)))
                ? Optional.empty()
                : Optional.of(AmountSteps.unclear(IncomeTexts.AMOUNT_UNUSABLE));
    }

    private Result sum(YearFacts facts, List<DocumentFact> papers) {
        Paper paper = inputs.papers().getFirst();
        List<ValueFact> amounts =
                papers.stream().flatMap(document -> paper.values(document).stream()).toList();
        Steps steps = new Steps();
        steps.round(steps.sum(amounts.stream().map(Steps::value).toList()));
        return new Result(steps.all(), doubt(facts, papers, paper.field()));
    }

    private static Optional<String> doubt(
            YearFacts facts, List<DocumentFact> papers, String field) {
        if (!Fault.is("higher")
                && field.equals(REFUND)
                && papers.stream().anyMatch(HealthSum::isRefundHigher)) {
            return Optional.of(HealthTexts.REFUND_HIGHER);
        }
        boolean isTwice =
                SamePaper.isAmong(papers, "invoice_number")
                        || papers.stream()
                                .anyMatch(document -> SamePaper.isTwiceOn(document, field));
        if (isTwice && !Fault.is("twice")) {
            return Optional.of(GuideNotes.PAPER_TWICE);
        }
        return !Fault.is("year") && OtherYear.isAmong(papers, "invoice_date", facts.year())
                ? Optional.of(HealthTexts.OTHER_YEAR)
                : Optional.empty();
    }

    private static boolean isRefundHigher(DocumentFact bill) {
        return total(bill, REFUND).compareTo(total(bill, "amount_total")) > 0
                && !Paper.values(bill, "amount_total").isEmpty();
    }

    private static BigDecimal total(DocumentFact bill, String field) {
        return Paper.values(bill, field).stream()
                .flatMap(value -> value.money().stream())
                .map(Money::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
