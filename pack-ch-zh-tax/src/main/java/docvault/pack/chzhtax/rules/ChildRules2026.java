package docvault.pack.chzhtax.rules;

import java.util.List;
import java.util.Optional;

/** The rules C23, C30 and C31 of docs/spec/07, section 11, with the constants of 2026. */
final class ChildRules2026 {

    private static final String CHILDCARE = "ch-zh-tax.line.deductions.376";
    private static final String CHILDREN = "ch-zh-tax.line.income_total.370";

    static final List<Formula> FORMULAS =
            List.of(
                    new ChildcareFormula(
                            CHILDCARE + ".state",
                            constant("childcare_limit.state"),
                            constant("childcare_age"),
                            Optional.of(constant("childcare_flat_part.state"))),
                    new ChildcareFormula(
                            CHILDCARE + ".federal",
                            constant("childcare_limit.federal"),
                            constant("childcare_age"),
                            Optional.empty()),
                    new ChildDeductionFormula(
                            CHILDREN + ".state",
                            constant("child_age.state"),
                            constant("child_deduction.state")),
                    new ChildDeductionFormula(
                            CHILDREN + ".federal",
                            constant("child_age.federal"),
                            constant("child_deduction.federal")),
                    new CoupleDeductionFormula(
                            "ch-zh-tax.line.income_total.365.federal",
                            constant("couple_deduction.federal")));

    private ChildRules2026() {}

    private static RuleConstant constant(String shortId) {
        return Constants2026.ALL.stream()
                .filter(constant -> constant.id().equals("ch-zh-tax.2026." + shortId))
                .findFirst()
                .orElseThrow();
    }
}
