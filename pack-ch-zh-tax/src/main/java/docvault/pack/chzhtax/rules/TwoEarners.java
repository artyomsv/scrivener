package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Rule C24, line 290: a deduction from the lower earned income of a couple. An open question is a
 * doubt only if it changes the amount: the lowest and the highest possible income then differ.
 *
 * @param rate the state tax has none, and then the whole income counts
 * @param min as above
 */
record TwoEarners(
        String column, Optional<RuleConstant> rate, Optional<RuleConstant> min, RuleConstant max)
        implements Formula {

    static final String CIRCULAR_30 = "ch-zh-tax.src.estv_circular_30";

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal TWO = new BigDecimal("2");

    @Override
    public String lineId() {
        return PensionFormulas.LINE + "290" + column;
    }

    /** Only the circular says what counts as earned income for the federal tax. */
    @Override
    public List<String> sources() {
        return rate.isPresent() && !Fault.is("source") ? List.of(CIRCULAR_30) : List.of();
    }

    @Override
    public Set<String> parts(YearFacts facts) {
        if (Fault.is("parts")) {
            return Set.of();
        }
        LineInputs inputs = LineInputs.of(Inputs2026.ALL, "deductions.290");
        return Stream.concat(
                        inputs.lines().stream().map("ch-zh-tax.line."::concat),
                        inputs.compared().stream().map(place -> "ch-zh-tax.line." + place + column))
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        if (!Fault.is("single")
                && facts.persons().stream().noneMatch(person -> person.role().equals("PARTNER"))) {
            return AmountSteps.nothing();
        }
        ReturnFacts data = new ReturnFacts(facts, entries);
        Stream<Money> own =
                Stream.of("earned_income_other_p1", "earned_income_other_p2", "line_280")
                        .flatMap(entry -> data.answers().amount(entry).stream());
        if (!Fault.is("usable")
                && !Stream.concat(otherLines.values().stream(), own)
                        .allMatch(amount -> Steps.isUsable(Optional.of(amount)))) {
            return AmountSteps.unclear(PensionTexts.AMOUNT_UNUSABLE);
        }
        EarnedRest one = EarnedRest.of(Who.ONE, column, data, otherLines);
        EarnedRest two = EarnedRest.of(Who.TWO, column, data, otherLines);
        BigDecimal low = francs(deduction(one.lowest().min(two.lowest())));
        BigDecimal high = francs(deduction(highest(one, two)));
        Optional<String> doubt =
                low.compareTo(high) == 0
                        ? Optional.empty()
                        : Optional.of(EarnerTexts.LOWER_UNCLEAR);
        if (!one.isEarner() || !two.isEarner()) {
            return new Result(List.of(), doubt);
        }
        Steps steps = new Steps();
        BigDecimal first = one.rest(steps);
        BigDecimal second = two.rest(steps);
        BigDecimal lower =
                steps.add(
                        "two_earners_lower",
                        List.of(Steps.amount(first), Steps.amount(second)),
                        (Fault.is("higher") ? first.max(second) : first.min(second))
                                .max(BigDecimal.ZERO));
        steps.round(write(steps, lower));
        return new Result(steps.all(), doubt);
    }

    /**
     * With work together, the canton takes the income of both, and the federal tax gives each
     * person one half.
     */
    private BigDecimal highest(EarnedRest one, EarnedRest two) {
        BigDecimal lower = one.highest().min(two.highest());
        if (Fault.is("together") || (!one.self() && !two.self())) {
            return lower;
        }
        BigDecimal both = one.highest().add(two.highest());
        return lower.max(rate.isPresent() ? both.divide(TWO, 10, RoundingMode.HALF_UP) : both);
    }

    private BigDecimal write(Steps steps, BigDecimal lower) {
        if (rate.isEmpty() || min.isEmpty()) {
            return steps.min(List.of(Steps.amount(lower), Steps.constant(max)));
        }
        return steps.add(
                "two_earners_share",
                List.of(
                        Steps.amount(lower),
                        Steps.constant(rate.get()),
                        Steps.constant(min.get()),
                        Steps.constant(max)),
                deduction(lower));
    }

    private BigDecimal deduction(BigDecimal lower) {
        BigDecimal income = lower.max(BigDecimal.ZERO);
        BigDecimal least = min.map(RuleConstant::value).orElse(income);
        if (rate.isEmpty() || (income.compareTo(least) < 0 && !Fault.is("below_min"))) {
            return income.min(max.value());
        }
        return income.multiply(rate.get().value())
                .divide(HUNDRED, 10, RoundingMode.HALF_UP)
                .max(Fault.is("min") ? BigDecimal.ZERO : least)
                .min(Fault.is("max") ? income : max.value());
    }

    private static BigDecimal francs(BigDecimal amount) {
        return amount.setScale(0, RoundingMode.HALF_UP);
    }
}
