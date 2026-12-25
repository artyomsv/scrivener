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

    BigDecimal min(List<Operand> operands) {
        return add("min", operands, Collections.min(operands.stream().map(Steps::francs).toList()));
    }

    BigDecimal percent(BigDecimal of, RuleConstant rate) {
        BigDecimal part = of.multiply(rate.value()).divide(HUNDRED, 10, RoundingMode.HALF_UP);
        return add("percent", List.of(amount(of), constant(rate)), part);
    }

    /** docs/spec/07, 10.5: the exact amount stays visible beside the rounded one. */
    BigDecimal round(BigDecimal exact) {
        return add("round", List.of(amount(exact)), exact.setScale(0, RoundingMode.HALF_UP));
    }

    /**
     * Writes down one step.
     *
     * @param operation also the end of the text key
     */
    BigDecimal add(String operation, List<Operand> operands, BigDecimal result) {
        steps.add(new Step("ch-zh-tax.step." + operation, operation, operands, money(result)));
        return result;
    }

    /** The result of an earlier step. */
    static Operand amount(BigDecimal francs) {
        return operand(Optional.empty(), francs);
    }

    static Operand value(ValueFact value) {
        return new Operand(
                Optional.of(value.valueId()),
                Optional.empty(),
                Optional.empty(),
                value.money(),
                Optional.empty());
    }

    /** Another line or an own entry, by its full ID. */
    static Operand reference(String id, Money amount) {
        return operand(Optional.of(id), amount.amount());
    }

    static Operand constant(RuleConstant constant) {
        boolean money = constant.unit() == Unit.CHF;
        return new Operand(
                Optional.empty(),
                Optional.of(constant.id()),
                Optional.empty(),
                money ? Optional.of(money(constant.value())) : Optional.empty(),
                money ? Optional.empty() : Optional.of(constant.value()));
    }

    /** An amount below 0, in another currency or without a number is nothing to count with. */
    static boolean isUsable(Optional<Money> money) {
        return money.filter(known -> known.currency().equals(CHF) && known.amount().signum() >= 0)
                .isPresent();
    }

    private static Operand operand(Optional<String> refId, BigDecimal francs) {
        return new Operand(
                Optional.empty(),
                Optional.empty(),
                refId,
                Optional.of(money(francs)),
                Optional.empty());
    }

    private static BigDecimal francs(Operand operand) {
        return operand.money().orElseThrow().amount();
    }

    private static Money money(BigDecimal francs) {
        return new Money(francs, CHF);
    }
}
