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

/**
 * Rule C17, line 613. The amount follows the child deduction: a child with half a deduction gives
 * half the amount (guide 2026, page 15, number 15).
 *
 * @param deductions the lines with the child deductions
 * @param whole the deduction for one child
 * @param extra the amount for one child with a whole deduction
 */
record PremiumChildren(
        String lineId, List<String> deductions, RuleConstant whole, RuleConstant extra)
        implements Formula {

    private static final BigDecimal TWO = new BigDecimal("2");

    @Override
    public Set<String> parts(YearFacts facts) {
        return Set.copyOf(deductions);
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        Steps steps = new Steps();
        List<Operand> parts = new ArrayList<>();
        for (String line : deductions) {
            Money deduction = otherLines.get(line);
            if (deduction == null || deduction.amount().signum() == 0) {
                continue;
            }
            BigDecimal[] halves =
                    deduction.amount().multiply(TWO).divideAndRemainder(whole.value());
            if (!Steps.isUsable(Optional.of(deduction)) || halves[1].signum() != 0) {
                return new Result(List.of(), Optional.of(PremiumTexts.CHILDREN));
            }
            List<Operand> operands =
                    List.of(
                            Steps.reference(line, deduction),
                            Steps.constant(whole),
                            Steps.constant(extra));
            // Half of a whole number has one decimal place, so this is exact.
            BigDecimal part = halves[0].multiply(extra.value()).divide(TWO);
            parts.add(Steps.amount(steps.add("premium_child", operands, part)));
        }
        if (!parts.isEmpty()) {
            steps.round(steps.sum(parts));
        }
        return new Result(steps.all(), Optional.empty());
    }
}
