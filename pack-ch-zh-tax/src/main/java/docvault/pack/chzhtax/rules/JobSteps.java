package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.Step;
import docvault.pack.api.ValueFact;
import docvault.pack.chzhtax.rules.Formula.Result;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Writes down a calculation in Swiss francs, step by step. */
final class JobSteps {

    static final String CHF = "CHF";

    private final List<Step> steps = new ArrayList<>();

    static Result nothing() {
        return new Result(List.of(), Optional.empty());
    }

    static Result nothing(String doubt) {
        return new Result(List.of(), Optional.of(doubt));
    }

    JobSteps add(String operation, BigDecimal result, List<Operand> operands) {
        steps.add(
                new Step(
                        "ch-zh-tax.step." + operation,
                        operation,
                        operands,
                        new Money(result, CHF)));
        return this;
    }

    /** The smaller one of the amount until here and a limit. */
    JobSteps limit(RuleConstant limit) {
        BigDecimal amount = last();
        return add(
                "year_limit", amount.min(limit.value()), List.of(money(amount), constant(limit)));
    }

    /** docs/spec/07, 10.5: the form has no Rappen. */
    Result round(Optional<String> doubt, Optional<String> note) {
        BigDecimal amount = last();
        add("round_francs", amount.setScale(0, RoundingMode.HALF_UP), List.of(money(amount)));
        return new Result(steps, doubt, note);
    }

    Result round(Optional<String> doubt) {
        return round(doubt, Optional.empty());
    }

    private BigDecimal last() {
        return steps.getLast().result().amount();
    }

    static Operand constant(RuleConstant constant) {
        boolean francs =
                switch (constant.unit()) {
                    case CHF, CHF_PER_DAY, CHF_PER_KM -> true;
                    case PERCENT, PER_MILLE, DAYS, YEARS -> false;
                };
        return new Operand(
                Optional.empty(),
                Optional.of(constant.id()),
                Optional.empty(),
                francs ? Optional.of(new Money(constant.value(), CHF)) : Optional.empty(),
                francs ? Optional.empty() : Optional.of(constant.value()));
    }

    static Operand answer(String shortId, BigDecimal number) {
        return new Operand(
                Optional.empty(),
                Optional.empty(),
                Optional.of(OwnForms.PREFIX + shortId),
                Optional.empty(),
                Optional.of(number));
    }

    /** An own amount or another line of the form. */
    static Operand reference(String refId, Money amount) {
        return new Operand(
                Optional.empty(),
                Optional.empty(),
                Optional.of(refId),
                Optional.of(amount),
                Optional.empty());
    }

    static Operand value(ValueFact value, Money amount) {
        return new Operand(
                Optional.of(value.valueId()),
                Optional.empty(),
                Optional.empty(),
                Optional.of(amount),
                Optional.empty());
    }

    /** A box of a paper: 1 for a cross, 0 for none. */
    static Operand box(ValueFact value) {
        BigDecimal number = value.text().equals("true") ? BigDecimal.ONE : BigDecimal.ZERO;
        return new Operand(
                Optional.of(value.valueId()),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(number));
    }

    static Operand money(BigDecimal amount) {
        return new Operand(
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(new Money(amount, CHF)),
                Optional.empty());
    }
}
