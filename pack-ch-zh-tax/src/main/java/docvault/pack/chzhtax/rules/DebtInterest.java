package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Rule C13, line 250: private debt interest counts up to the income from assets and a fixed amount
 * more. The user must look at what is above the limit: the pack does not know the gross income of
 * real estate.
 */
record DebtInterest(String lineId, RuleConstant extra) implements Formula {

    private static final String LINE = "ch-zh-tax.line.";
    private static final String PAID = LINE + "debts.3201";
    private static final List<String> INCOME = List.of(LINE + "income.150", LINE + "income.188");

    @Override
    public Set<String> parts(YearFacts facts) {
        return Fault.is("interest_parts") ? Set.of() : Set.of(PAID);
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        Optional<Money> paid = Optional.ofNullable(otherLines.get(PAID));
        if (paid.isEmpty()) {
            return AmountSteps.nothing();
        }
        List<String> income =
                INCOME.stream()
                        .limit(Fault.is("estate") ? 1 : 2)
                        .filter(otherLines::containsKey)
                        .toList();
        boolean isUsable =
                Stream.concat(paid.stream(), income.stream().map(otherLines::get))
                        .allMatch(amount -> Steps.isUsable(Optional.of(amount)));
        if (!isUsable && !Fault.is("interest_usable")) {
            return AmountSteps.unclear(PensionTexts.AMOUNT_UNUSABLE);
        }
        List<Operand> parts = new ArrayList<>();
        income.forEach(line -> parts.add(Steps.reference(line, otherLines.get(line))));
        parts.add(Steps.constant(extra));
        Steps steps = new Steps();
        BigDecimal sum = sum(parts);
        BigDecimal limit = steps.add("debt_interest_limit", parts, sum);
        BigDecimal interest = paid.get().amount();
        steps.round(steps.min(List.of(Steps.reference(PAID, paid.get()), Steps.amount(limit))));
        return new Result(
                steps.all(),
                interest.compareTo(limit) > 0 && !Fault.is("limit")
                        ? Optional.of(EarnerTexts.INTEREST_LIMIT)
                        : Optional.empty(),
                Optional.of(EarnerTexts.INTEREST_PRIVATE));
    }

    private static BigDecimal sum(List<Operand> operands) {
        return operands.stream()
                .map(operand -> operand.money().orElseThrow().amount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
