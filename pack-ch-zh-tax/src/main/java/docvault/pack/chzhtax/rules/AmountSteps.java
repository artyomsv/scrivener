package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.Step;
import docvault.pack.api.ValueFact;
import docvault.pack.chzhtax.rules.Formula.Result;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;

/** Exact steps with francs, and the only place where a step rounds (docs/spec/07, 10.5). */
final class AmountSteps {

    private static final String FRANCS = "CHF";

    private static final BigDecimal FIVE_RAPPEN_PER_FRANC = new BigDecimal("20");

    private AmountSteps() {}

    static boolean isFrancs(Money money) {
        return money.currency().equals(FRANCS);
    }

    /** The key of a note, if a person must look at one of these amounts. */
    static Optional<String> doubt(List<ValueFact> values) {
        if (values.isEmpty()) {
            return Optional.of(AssetTexts.VALUE_MISSING);
        }
        return values.stream()
                .map(value -> doubt(value.money()))
                .flatMap(Optional::stream)
                .findFirst();
    }

    static Optional<String> doubt(Optional<Money> money) {
        if (money.filter(AmountSteps::isFrancs).isEmpty()) {
            return Optional.of(AssetTexts.NOT_FRANCS);
        }
        return money.get().amount().signum() < 0
                ? Optional.of(AssetTexts.NEGATIVE)
                : Optional.empty();
    }

    static Operand value(ValueFact value) {
        return new Operand(
                Optional.of(value.valueId()),
                Optional.empty(),
                Optional.empty(),
                value.money(),
                Optional.empty());
    }

    static Operand reference(String refId, Money money) {
        return new Operand(
                Optional.empty(),
                Optional.empty(),
                Optional.of(refId),
                Optional.of(money),
                Optional.empty());
    }

    static Operand rate(RuleConstant constant) {
        return new Operand(
                Optional.empty(),
                Optional.of(constant.id()),
                Optional.empty(),
                Optional.empty(),
                Optional.of(constant.value()));
    }

    /** The result of the step before. */
    static Operand result(Step step) {
        return new Operand(
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(step.result()),
                Optional.empty());
    }

    static BigDecimal sum(List<ValueFact> values) {
        return values.stream()
                .map(value -> value.money().orElseThrow().amount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static Step add(List<Operand> operands) {
        BigDecimal sum =
                operands.stream()
                        .map(operand -> operand.money().orElseThrow().amount())
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        return step("add_amounts", operands, sum);
    }

    static Step step(String operation, List<Operand> operands, BigDecimal result) {
        return new Step(
                AssetTexts.STEP + operation, operation, operands, new Money(result, FRANCS));
    }

    /** Half up to whole francs. The step holds the exact and the rounded amount. */
    static Step toFrancs(Operand exact) {
        BigDecimal amount = exact.money().orElseThrow().amount();
        return step("round_to_francs", List.of(exact), amount.setScale(0, RoundingMode.HALF_UP));
    }

    /** Only for the claim to withholding tax. */
    static Step toFiveRappen(Operand exact) {
        BigDecimal pieces =
                exact.money()
                        .orElseThrow()
                        .amount()
                        .multiply(FIVE_RAPPEN_PER_FRANC)
                        .setScale(0, RoundingMode.HALF_UP);
        return step(
                "round_to_five_rappen",
                List.of(exact),
                pieces.divide(FIVE_RAPPEN_PER_FRANC, 2, RoundingMode.UNNECESSARY));
    }

    /** One entry of the form from some amounts of a paper. */
    static Result roundedSum(List<ValueFact> values) {
        List<Operand> operands = values.stream().map(AmountSteps::value).toList();
        if (operands.size() == 1) {
            return new Result(List.of(toFrancs(operands.getFirst())), Optional.empty());
        }
        Step exact = add(operands);
        return new Result(List.of(exact, toFrancs(result(exact))), Optional.empty());
    }

    /** Nothing to write, which is not 0. */
    static Result nothing() {
        return new Result(List.of(), Optional.empty());
    }

    /** No amount, and a person must look. */
    static Result unclear(String noteKey) {
        return new Result(List.of(), Optional.of(noteKey));
    }
}
