package docvault.pack.chzhtax.rules;

import java.util.Map;

/** The texts of the totals C06, C25 and C26 in German. */
final class TotalTexts {

    static final String COMPARE = "ch-zh-tax.note.total_compare";
    static final String BELOW_ZERO = "ch-zh-tax.note.deductions_above_income";

    static final Map<String, String> GERMAN =
            Map.of(
                    COMPARE,
                    "ZHprivateTax rechnet dieses Total selbst. Vergleichen Sie nur.",
                    BELOW_ZERO,
                    "Die Abzüge sind höher als die Einkünfte. Bitte prüfen, was das Formular hier"
                            + " verlangt.",
                    "ch-zh-tax.step.income_less_deductions",
                    "Einkünfte abzüglich Abzüge");

    private TotalTexts() {}
}
