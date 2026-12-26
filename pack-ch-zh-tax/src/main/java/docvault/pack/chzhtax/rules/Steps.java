package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.Step;
import docvault.pack.api.ValueFact;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/** Writes down a calculation, one call for each step. All amounts are Swiss francs. */
final class Steps {

    private static final String KEY = "ch-zh-tax.step.";

    private static final String CHF = "CHF";

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final List<Step> steps = new ArrayList<>();

    List<Step> all() {
        return List.copyOf(steps);
    }

    Steps addAll(List<Step> others) {
        steps.addAll(others);
        return this;
    }

    BigDecimal sum(List<Operand> operands) {
        BigDecimal total =
                operands.stream().map(Steps::francs).reduce(BigDecimal.ZERO, BigDecimal::add);
        return add("sum", operands, total);
    }

    /** The sum of some papers, and then its rounding. */
    BigDecimal roundedSum(List<ValueFact> values) {
        return round(sum(values.stream().map(Operands::value).toList()));
    }

    BigDecimal min(List<Operand> operands) {
        return add("min", operands, Collections.min(operands.stream().map(Steps::francs).toList()));
    }

    BigDecimal percent(BigDecimal of, RuleConstant rate) {
        BigDecimal part = of.multiply(rate.value()).divide(HUNDRED, 10, RoundingMode.HALF_UP);
        return add("percent", List.of(Operands.amount(of), Operands.constant(rate)), part);
    }

    /** docs/spec/07, 10.5: the exact amount stays visible beside the rounded one. */
    BigDecimal round(BigDecimal exact) {
        return add(
                "round", List.of(Operands.amount(exact)), exact.setScale(0, RoundingMode.HALF_UP));
    }

    /**
     * Writes down one step.
     *
     * @param operation also the end of the text key
     */
    BigDecimal add(String operation, List<Operand> operands, BigDecimal result) {
        steps.add(new Step(KEY + operation, operation, operands, money(result)));
        return result;
    }

    /** One step for a list of steps that another class keeps. */
    static Step step(String operation, List<Operand> operands, BigDecimal result) {
        return new Step(KEY + operation, operation, operands, money(result));
    }

    /** An amount below 0, in another currency or without a number is nothing to count with. */
    static boolean isUsable(Optional<Money> money) {
        return money.filter(known -> known.currency().equals(CHF) && known.amount().signum() >= 0)
                .isPresent();
    }

    private static BigDecimal francs(Operand operand) {
        return operand.money().orElseThrow().amount();
    }

    private static Money money(BigDecimal francs) {
        return new Money(francs, CHF);
    }
}
