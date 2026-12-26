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
import java.util.Set;

/** Rule C28, line 324: the donations of the year count from a minimum up to a share of line 310. */
record CharityDonations(String column, RuleConstant min, RuleConstant rate) implements Formula {

    @Override
    public String lineId() {
        return "ch-zh-tax.line.income_total.324" + column;
    }

    @Override
    public Set<String> parts(YearFacts facts) {
        return Set.of(NetIncome.lineId(column));
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        LineInputs inputs = LineInputs.of(Inputs2026.ALL, "income_total.324");
        PaperValues found = PaperValues.of(inputs, facts, Household.of(facts, entries));
        List<ValueFact> amounts = found.of("amount");
        if (found.open() || amounts.isEmpty()) {
            return AmountSteps.nothing();
        }
        List<DocumentFact> papers =
                facts.documents().stream()
                        .filter(paper -> amounts.stream().anyMatch(paper.values()::contains))
                        .toList();
        if (!Fault.is("gift_child")
                && !papers.stream().allMatch(paper -> Household.isOfAdults(facts, paper))) {
            return AmountSteps.unclear(AssetTexts.OTHER_OWNER);
        }
        Optional<Money> net = Optional.ofNullable(otherLines.get(NetIncome.lineId(column)));
        if (net.isEmpty()) {
            return AmountSteps.unclear(HealthTexts.NO_NET_INCOME);
        }
        if (!ReturnFacts.areUsable(amounts) || !AmountSteps.isFrancs(net.get())) {
            return AmountSteps.unclear(IncomeTexts.AMOUNT_UNUSABLE);
        }
        return new Result(
                steps(amounts, net.get()).all(),
                doubt(facts, papers),
                Optional.of(HealthTexts.CHARITY));
    }

    private Steps steps(List<ValueFact> amounts, Money net) {
        Steps steps = new Steps();
        BigDecimal given = steps.sum(amounts.stream().map(Steps::value).toList());
        if (given.setScale(Fault.is("min") ? 0 : 2, java.math.RoundingMode.HALF_UP)
                        .compareTo(min.value())
                < (Fault.is("reach") ? 1 : 0)) {
            steps.add(
                    "donation_below_min",
                    List.of(Steps.amount(given), Steps.constant(min)),
                    BigDecimal.ZERO);
            return steps;
        }
        BigDecimal limit =
                steps.add(
                        "donation_limit",
                        NetIncome.operands(net, column, rate),
                        NetIncome.share(net, rate));
        steps.round(
                steps.min(
                        Fault.is("limit")
                                ? List.of(Steps.amount(given))
                                : List.of(Steps.amount(given), Steps.amount(limit))));
        return steps;
    }

    private static Optional<String> doubt(YearFacts facts, List<DocumentFact> papers) {
        boolean isTwice =
                SamePaper.isAmong(papers, "date")
                        || papers.stream().anyMatch(paper -> SamePaper.isTwiceOn(paper, "amount"));
        if (isTwice && !Fault.is("gift_twice")) {
            return Optional.of(GuideNotes.PAPER_TWICE);
        }
        return !Fault.is("gift_year") && OtherYear.isAmong(papers, "date", facts.year())
                ? Optional.of(HealthTexts.OTHER_YEAR)
                : Optional.empty();
    }
}
