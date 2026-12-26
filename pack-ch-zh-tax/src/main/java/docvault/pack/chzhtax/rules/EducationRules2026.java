package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.Formula.Result;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/** The rule C20 of docs/spec/07, section 11: form 367 and the line 16.2 of form 300. */
final class EducationRules2026 {

    private static final String LINE = "ch-zh-tax.line.education.";

    static final List<Formula> ALL =
            Stream.concat(
                            Stream.of(Who.ONE, Who.TWO).flatMap(EducationRules2026::form367),
                            Stream.of(".state", ".federal").flatMap(EducationRules2026::totals))
                    .toList();

    private EducationRules2026() {}

    private static Stream<Formula> form367(Who who) {
        int costs = who.code(2900, 3);
        int others = who.code(2901, 3);
        String paid = LINE + who.code(2902, 3);
        String allowed = LINE + who.code(2920, 1);
        return Stream.of(
                PaperSum.of("education." + costs, "amount", "invoice_number"),
                PaperSum.of("education." + others, "paid_by_others", "invoice_number"),
                new SelfPaid(paid, LINE + costs, LINE + others),
                new Allowed(allowed + ".state", paid, who, limit(".state")),
                new Allowed(allowed + ".federal", paid, who, limit(".federal")));
    }

    private static Stream<Formula> totals(String column) {
        String total = LINE + "292" + column;
        List<String> persons = List.of(LINE + "2920" + column, LINE + "2921" + column);
        return Stream.of(
                new Total(total, persons),
                new Total("ch-zh-tax.line.deductions.292" + column, List.of(total)));
    }

    private static RuleConstant limit(String column) {
        String id = "ch-zh-tax.2026.education_limit" + column;
        return Constants2026.ALL.stream()
                .filter(constant -> constant.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private static Result noAmount(String noteKey) {
        return Result.unclear(noteKey);
    }

    /** The costs less what somebody else paid. */
    private record SelfPaid(String lineId, String costs, String others) implements Formula {

        /** An own entry can fill only one of the two lines. A missing one is not 0. */
        @Override
        public Result result(
                YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
            Money all = otherLines.get(costs);
            Money less = otherLines.get(others);
            if (all == null || less == null) {
                return noAmount(GuideNotes.ANSWER_MISSING);
            }
            BigDecimal rest = all.amount().subtract(less.amount());
            if (less.amount().signum() < 0 || rest.signum() < 0) {
                return noAmount(IncomeTexts.PAID_BY_OTHERS);
            }
            List<Operand> operands =
                    List.of(Operands.reference(costs, all), Operands.reference(others, less));
            Steps steps = new Steps();
            steps.round(steps.add("subtract", operands, rest));
            return new Result(steps.all(), Optional.empty());
        }
    }

    /** The limit of the column, only for a person who said that the conditions are met. */
    private record Allowed(String lineId, String paid, Who who, RuleConstant limit)
            implements Formula {

        @Override
        public Result result(
                YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
            Money amount = otherLines.get(paid);
            OwnAnswers answers = new OwnAnswers(entries, Household.adults(facts));
            if (amount == null || !answers.says(who.own("education_allowed"), "YES")) {
                return Result.nothing();
            }
            if (!Steps.isUsable(Optional.of(amount))) {
                return noAmount(IncomeTexts.AMOUNT_UNUSABLE);
            }
            Steps steps = new Steps();
            steps.round(
                    steps.min(List.of(Operands.reference(paid, amount), Operands.constant(limit))));
            return new Result(steps.all(), Optional.empty());
        }
    }

    /** The sum of the lines that have an amount. */
    private record Total(String lineId, List<String> lines) implements Formula {

        /** One person can have an amount while that of the other one is open. */
        @Override
        public Set<String> leftOut() {
            return Set.copyOf(lines);
        }

        @Override
        public Result result(
                YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
            List<Operand> amounts =
                    lines.stream()
                            .filter(otherLines::containsKey)
                            .map(line -> Operands.reference(line, otherLines.get(line)))
                            .toList();
            if (amounts.isEmpty()) {
                return Result.nothing();
            }
            Steps steps = new Steps();
            steps.round(steps.sum(amounts));
            return new Result(steps.all(), Optional.empty());
        }
    }
}
