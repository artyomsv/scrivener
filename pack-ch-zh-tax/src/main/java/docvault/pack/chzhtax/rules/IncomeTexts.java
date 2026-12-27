package docvault.pack.chzhtax.rules;

import java.util.Map;

/**
 * The notes of the rules C01 to C03 and C20 and their German texts, a step that only C20 has, and
 * the step of the salary certificate.
 */
final class IncomeTexts {

    static final String AMOUNT_UNUSABLE = "ch-zh-tax.note.income_amount_unusable";
    static final String ADD_LIST = "ch-zh-tax.note.salary_add_list";
    static final String TWICE_ON_PAPER = "ch-zh-tax.note.salary_twice_on_paper";
    static final String SOURCE_TAX = "ch-zh-tax.note.side_job_source_tax";
    static final String PAID_BY_OTHERS = "ch-zh-tax.note.education_paid_by_others";

    static final Map<String, String> GERMAN =
            Map.of(
                    AMOUNT_UNUSABLE,
                    "Ein Betrag ist negativ, nicht lesbar oder nicht in Franken.",
                    ADD_LIST,
                    "Mehr als ein Lohnausweis im Haupterwerb: Summe prüfen und eine Liste"
                            + " beilegen.",
                    TWICE_ON_PAPER,
                    "Ein Lohnausweis hat mehr als einen Nettolohn.",
                    SOURCE_TAX,
                    "Der Lohnausweis zeigt eine Quellensteuer. Prüfen: Einkommen mit einer"
                            + " Quellensteuer gemäss dem Bundesgesetz gegen die Schwarzarbeit"
                            + " gehört nicht in diese Zeile.",
                    PAID_BY_OTHERS,
                    "Der Beitrag anderer ist höher als die Kosten.",
                    "ch-zh-tax.step.subtract",
                    "Differenz",
                    "ch-zh-tax.step." + SalarySum.STEP,
                    "Bruttolohn abzüglich Beiträge");

    private IncomeTexts() {}
}
