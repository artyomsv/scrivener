package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.ValueFact;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

/**
 * What one person of a couple earned, and what comes off it before the two-earner deduction (rule
 * C24). What no source settles is not in the rest. It moves only the lowest or the highest rest.
 *
 * @param income nothing if the person has no earned income
 * @param self with work of its own, both persons can have one income together
 */
// holds content
record EarnedRest(
        List<Operand> income,
        List<Operand> costs,
        BigDecimal lowest,
        BigDecimal highest,
        boolean self) {

    private static final String INCOME = "ch-zh-tax.line.income.";
    private static final String DEDUCTIONS = PensionFormulas.LINE;
    private static final String OTHER = "earned_income_other";
    private static final String FUND = "pension_fund_purchase";
    private static final String OWN_FUND = "line_280";

    /** By the codes of person 1. */
    private static final int[] SALARY = {100, 102};

    private static final int[] SELF = {120, 122};
    private static final int[] REPLACED = {140, 142};
    private static final int WITH_FAMILY = 142;

    static EarnedRest of(Who who, String column, ReturnFacts data, Map<String, Money> lines) {
        List<Operand> self = income(who, lines, SELF);
        List<Operand> other = other(who, data);
        List<Operand> replaced = income(who, lines, REPLACED);
        boolean isFederal = column.equals(".federal") && !Fault.is("allowance");
        List<Operand> income = new ArrayList<>(income(who, lines, SALARY));
        income.addAll(self);
        // The own entry can be the same money as the lines of the work of its own.
        income.addAll(self.isEmpty() || Fault.is("beside") ? other : List.of());
        income.addAll(isFederal ? replaced : List.of());
        BigDecimal more =
                sum(isFederal ? List.of() : replaced).add(sum(self.isEmpty() ? List.of() : other));
        boolean isOwn = sum(self).signum() != 0 || sum(other).signum() != 0;
        if (sum(income).signum() <= 0) {
            return new EarnedRest(List.of(), List.of(), BigDecimal.ZERO, more, isOwn);
        }
        List<Operand> costs = costs(who, column, data, lines);
        BigDecimal rest = sum(income).subtract(sum(costs));
        boolean hasFamily = !data.papers(who, "family_allowance").isEmpty();
        BigDecimal family = sum(income(who, lines, WITH_FAMILY));
        BigDecimal less =
                sum(Fault.is("shared") ? List.of() : shared(who, data))
                        .add(sum(Fault.is("purchase") ? List.of() : deductions(column, lines, 264)))
                        .add(
                                isFederal && hasFamily && !Fault.is("family")
                                        ? family
                                        : BigDecimal.ZERO);
        return new EarnedRest(income, costs, rest.subtract(less), rest.add(more), isOwn);
    }

    boolean isEarner() {
        return !income.isEmpty();
    }

    /** Writes the steps down, and gives the rest. */
    BigDecimal rest(Steps steps) {
        BigDecimal earned = steps.add("two_earners_income", income, sum(income));
        if (costs.isEmpty()) {
            return earned;
        }
        BigDecimal off = steps.add("two_earners_costs", costs, sum(costs));
        return steps.add(
                "two_earners_rest",
                List.of(Steps.amount(earned), Steps.amount(off)),
                earned.subtract(off));
    }

    private static List<Operand> costs(
            Who who, String column, ReturnFacts data, Map<String, Money> lines) {
        List<Operand> costs =
                new ArrayList<>(deductions(column, lines, who.code(220, 20), who.code(260, 1)));
        if (data.answers().amount(OWN_FUND).isEmpty() && !Fault.is("fund")) {
            List<ValueFact> ofBoth = ofBoth(data);
            data.values(Fault.is("owner") ? Who.ANY : who, FUND, "amount").stream()
                    .filter(value -> !ofBoth.contains(value))
                    .map(Steps::value)
                    .forEach(costs::add);
        }
        return costs;
    }

    /** A purchase that can be of each person, or an own amount for both. */
    private static List<Operand> shared(Who who, ReturnFacts data) {
        Optional<Money> own = data.answers().amount(OWN_FUND);
        if (own.isPresent()) {
            return List.of(Steps.reference(OwnForms.PREFIX + OWN_FUND, own.get()));
        }
        List<ValueFact> ofBoth = ofBoth(data);
        return data.values(who, FUND, "amount").stream()
                .filter(ofBoth::contains)
                .map(Steps::value)
                .toList();
    }

    private static List<ValueFact> ofBoth(ReturnFacts data) {
        List<ValueFact> two = data.values(Who.TWO, FUND, "amount");
        return data.values(Who.ONE, FUND, "amount").stream().filter(two::contains).toList();
    }

    private static List<Operand> other(Who who, ReturnFacts data) {
        String entry = who.own(OTHER);
        return data.answers().amount(entry).stream()
                .map(amount -> Steps.reference(OwnForms.PREFIX + entry, amount))
                .toList();
    }

    private static List<Operand> income(Who who, Map<String, Money> lines, int... codes) {
        return known(
                lines, IntStream.of(codes).mapToObj(code -> INCOME + who.code(code, 1)).toList());
    }

    private static List<Operand> deductions(String column, Map<String, Money> lines, int... codes) {
        return known(
                lines, IntStream.of(codes).mapToObj(code -> DEDUCTIONS + code + column).toList());
    }

    private static List<Operand> known(Map<String, Money> lines, List<String> ids) {
        return ids.stream()
                .filter(lines::containsKey)
                .map(id -> Steps.reference(id, lines.get(id)))
                .toList();
    }

    private static BigDecimal sum(List<Operand> operands) {
        return operands.stream()
                .map(operand -> operand.money().orElseThrow().amount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Override
    public String toString() {
        return "EarnedRest[income " + income.size() + "]";
    }
}
