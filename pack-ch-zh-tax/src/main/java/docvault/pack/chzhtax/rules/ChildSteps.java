package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.PersonFact;
import docvault.pack.api.Step;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.Formula.Result;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/** The parts of a result that the rules C23, C30 and C31 share. */
final class ChildSteps {

    static final String CURRENCY = "CHF";

    private ChildSteps() {}

    static List<PersonFact> children(YearFacts facts) {
        return facts.persons().stream().filter(person -> person.role().equals("CHILD")).toList();
    }

    /** The age that the child reaches in the tax year. Empty without a year of birth. */
    static Optional<Integer> age(YearFacts facts, PersonFact child) {
        return child.birthYear().map(born -> facts.year() - born);
    }

    static Step step(String operation, List<Operand> operands, BigDecimal result) {
        return new Step("ch-zh-tax.step." + operation, operation, operands, money(result));
    }

    static Operand value(ValueFact value) {
        return new Operand(
                Optional.of(value.valueId()),
                Optional.empty(),
                Optional.empty(),
                value.money(),
                Optional.empty());
    }

    static Operand constant(RuleConstant constant) {
        boolean isMoney = constant.unit() == Unit.CHF;
        return new Operand(
                Optional.empty(),
                Optional.of(constant.id()),
                Optional.empty(),
                isMoney ? Optional.of(money(constant.value())) : Optional.empty(),
                isMoney ? Optional.empty() : Optional.of(constant.value()));
    }

    static Operand amount(BigDecimal amount) {
        return new Operand(
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(money(amount)),
                Optional.empty());
    }

    static Operand count(long count) {
        return count(Optional.empty(), count);
    }

    static Operand ownCount(String shortId, long count) {
        return count(Optional.of(OwnForms.PREFIX + shortId), count);
    }

    private static Operand count(Optional<String> refId, long count) {
        return new Operand(
                Optional.empty(),
                Optional.empty(),
                refId,
                Optional.empty(),
                Optional.of(BigDecimal.valueOf(count)));
    }

    static Result nothing() {
        return new Result(List.of(), Optional.empty());
    }

    /** Without an amount: a number that can be wrong would look like an answer. */
    static Result doubt(String note) {
        return new Result(List.of(), Optional.of(note));
    }

    private static Money money(BigDecimal amount) {
        return new Money(amount, CURRENCY);
    }
}
