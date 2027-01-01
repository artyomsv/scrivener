package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.PersonFact;
import docvault.pack.api.Step;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.ChildcarePapers.Cost;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Rule C23 of docs/spec/07, section 11: the childcare costs of one column.
 *
 * @param limit the most for one child
 * @param age the child has not completed this year of its life
 * @param flatPart the percent of a flat bill that does not count. Empty if no source says it
 */
record ChildcareFormula(
        String lineId, RuleConstant limit, RuleConstant age, Optional<RuleConstant> flatPart)
        implements Formula {

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        if (new OwnAnswers(entries, List.of()).says("childcare_allowed", "NO")) {
            return Result.nothing();
        }
        ChildcarePapers papers = ChildcarePapers.of(facts);
        Optional<String> doubt =
                papers.doubt()
                        .or(() ->
                                Children.of(facts).stream()
                                        .flatMap(child -> doubt(facts, child, papers).stream())
                                        .findFirst());
        if (doubt.isPresent()) {
            return Result.unclear(doubt.get());
        }
        List<Step> steps = new ArrayList<>();
        List<BigDecimal> amounts = new ArrayList<>();
        for (PersonFact child : Children.of(facts)) {
            List<Cost> costs = costsOf(child.personId(), papers);
            if (!costs.isEmpty() && isYoung(facts, child)) {
                List<Step> own = costs.stream().map(this::cost).toList();
                Step deduction = deduction(own);
                steps.addAll(own);
                steps.add(deduction);
                amounts.add(deduction.result().amount());
            }
        }
        return amounts.isEmpty() ? Result.nothing() : sum(steps, amounts, twice(facts));
    }

    /**
     * A bill of one month and the statement of the year: the pack cannot see their months. Or two
     * amounts on one paper, for example a part and its total.
     */
    private static Optional<String> twice(YearFacts facts) {
        List<DocumentFact> papers = ChildcarePapers.documents(facts);
        boolean isTwice =
                SamePaper.isAmong(papers) || papers.stream().anyMatch(ChildcarePapers::isTwiceOn);
        return isTwice ? Optional.of(GuideNotes.PAPER_TWICE) : Optional.empty();
    }

    /** Only the year of birth is known, so the year of the last birthday is a question. */
    private Optional<String> doubt(YearFacts facts, PersonFact child, ChildcarePapers papers) {
        List<Cost> costs = costsOf(child.personId(), papers);
        if (costs.isEmpty()) {
            return Optional.empty();
        }
        Optional<Integer> reached = Children.age(facts, child);
        if (reached.filter(years -> years >= 0).isEmpty()) {
            return Optional.of(ChildNotes.BIRTH_YEAR);
        }
        if (reached.get() == lastYear()) {
            return Optional.of(ChildNotes.AGE);
        }
        boolean noRule =
                costs.stream()
                        .anyMatch(cost -> cost.flat() && (flatPart.isEmpty() || cost.hasSubsidy()));
        return isYoung(facts, child) && noRule ? Optional.of(ChildNotes.FLAT) : Optional.empty();
    }

    private boolean isYoung(YearFacts facts, PersonFact child) {
        return Children.age(facts, child).filter(years -> years < lastYear()).isPresent();
    }

    private int lastYear() {
        return age.value().intValueExact();
    }

    private static List<Cost> costsOf(UUID child, ChildcarePapers papers) {
        return papers.costs().stream().filter(cost -> cost.child().equals(child)).toList();
    }

    private Step cost(Cost cost) {
        if (cost.flat()) {
            RuleConstant part = flatPart.orElseThrow();
            BigDecimal total = cost.withoutParts();
            BigDecimal notAllowed = total.multiply(part.value()).movePointLeft(2);
            return Steps.step(
                    "childcare_cost_flat",
                    List.of(Operands.value(cost.total()), Operands.constant(part)),
                    total.subtract(notAllowed));
        }
        List<Operand> operands =
                Stream.of(Optional.of(cost.total()), cost.meals(), cost.subsidy())
                        .flatMap(Optional::stream)
                        .map(Operands::value)
                        .toList();
        return Steps.step("childcare_cost", operands, cost.withoutParts());
    }

    private Step deduction(List<Step> costs) {
        List<BigDecimal> amounts = costs.stream().map(cost -> cost.result().amount()).toList();
        List<Operand> operands = new ArrayList<>(operands(amounts));
        operands.add(Operands.constant(limit));
        operands.add(Operands.constant(age));
        return Steps.step("childcare_child", operands, total(amounts).min(limit.value()));
    }

    private static Result sum(List<Step> steps, List<BigDecimal> amounts, Optional<String> doubt) {
        BigDecimal sum = total(amounts);
        List<Step> all = new ArrayList<>(steps);
        all.add(Steps.step("childcare_sum", operands(amounts), sum));
        all.add(
                Steps.step(
                        "childcare_rounded",
                        operands(List.of(sum)),
                        sum.setScale(0, RoundingMode.HALF_UP)));
        return new Result(all, doubt);
    }

    private static List<Operand> operands(List<BigDecimal> amounts) {
        return amounts.stream().map(Operands::amount).toList();
    }

    private static BigDecimal total(List<BigDecimal> amounts) {
        return amounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
