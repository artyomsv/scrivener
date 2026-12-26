package docvault.pack.chzhtax.rules;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** The rules C06, C25 and C26 of docs/spec/07, section 11: the totals up to the net income. */
final class TotalRules2026 {

    private static final String TOTAL = "ch-zh-tax.line.income_total.";

    static final List<Formula> ALL =
            Stream.concat(
                            Stream.of(TotalSum.total("income.199")),
                            Stream.of(".state", ".federal").flatMap(TotalRules2026::column))
                    .toList();

    private TotalRules2026() {}

    private static Stream<Formula> column(String ending) {
        String income = TOTAL + "199" + ending;
        String deductions = TOTAL + "299" + ending;
        return Stream.of(
                TotalSum.total("deductions.299" + ending),
                TotalSum.total("income_total.199" + ending),
                TotalSum.total("income_total.299" + ending),
                new LineDifference(
                        TOTAL + "310" + ending,
                        income,
                        deductions,
                        Map.of(income, "complete_income", deductions, "complete_deductions"),
                        (operands, rest) ->
                                AmountSteps.step("income_less_deductions", operands, rest),
                        TotalTexts.BELOW_ZERO));
    }
}
