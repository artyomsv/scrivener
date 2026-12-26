package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.Step;
import docvault.pack.api.ValueFact;
import java.math.BigDecimal;
import java.util.Optional;

/** What a step can count with, and where each number comes from. */
final class Operands {

    private static final String CHF = "CHF";

    private Operands() {}

    /** A number that the calculation itself has made. */
    static Operand amount(BigDecimal francs) {
        return new Operand(
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(new Money(francs, CHF)),
                Optional.empty());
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

    /** The amount of a paper. */
    static Operand value(ValueFact value) {
        return new Operand(
                Optional.of(value.valueId()),
                Optional.empty(),
                Optional.empty(),
                value.money(),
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

    /** Another line or an own amount, by its full ID. */
    static Operand reference(String id, Money amount) {
        return new Operand(
                Optional.empty(),
                Optional.empty(),
                Optional.of(id),
                Optional.of(amount),
                Optional.empty());
    }

    /** An own number that is no money, for example of days or children. */
    static Operand answer(String shortId, BigDecimal number) {
        return new Operand(
                Optional.empty(),
                Optional.empty(),
                Optional.of(OwnForms.PREFIX + shortId),
                Optional.empty(),
                Optional.of(number));
    }

    static Operand constant(RuleConstant constant) {
        boolean isMoney =
                switch (constant.unit()) {
                    case CHF, CHF_PER_DAY, CHF_PER_KM -> true;
                    case PERCENT, PER_MILLE, DAYS, YEARS -> false;
                };
        return new Operand(
                Optional.empty(),
                Optional.of(constant.id()),
                Optional.empty(),
                isMoney ? Optional.of(new Money(constant.value(), CHF)) : Optional.empty(),
                isMoney ? Optional.empty() : Optional.of(constant.value()));
    }
}
