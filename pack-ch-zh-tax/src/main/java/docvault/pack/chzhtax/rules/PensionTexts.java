package docvault.pack.chzhtax.rules;

import java.util.Map;

/** The notes of the rules C14, C15 and C19, and the German texts of these rules. */
final class PensionTexts {

    /**
     * An amount below 0, in another currency or without a number. Or a paper without its amount.
     */
    static final String AMOUNT_UNUSABLE = "ch-zh-tax.note.pension_amount_unusable";

    static final String FUND_CONTRADICTS = "ch-zh-tax.note.pillar3a_fund_contradicts";
    static final String INCOME_UNCLEAR = "ch-zh-tax.note.pillar3a_income_unclear";
    static final String NOT_FULLY_PAID = "ch-zh-tax.note.pillar3a_not_fully_paid";
    static final String PURCHASE_YEAR = "ch-zh-tax.note.pillar3a_purchase_year";
    static final String GAP_NOT_PROVEN = "ch-zh-tax.note.pillar3a_gap_not_proven";
    static final String COUNTED_TWICE = "ch-zh-tax.note.pension_purchase_twice";
    static final String WITHDRAWAL = "ch-zh-tax.note.pension_purchase_withdrawal";

    static final Map<String, String> GERMAN =
            Map.of(
                    AMOUNT_UNUSABLE,
                    "Ein Betrag fehlt, ist negativ oder nicht in Franken.",
                    FUND_CONTRADICTS,
                    "Widerspruch: Ein Beleg oder Ihre Eingabe zeigt Beiträge an die 2. Säule, Ihre"
                            + " Antwort ist Nein.",
                    INCOME_UNCLEAR,
                    "Das Erwerbseinkommen ist nicht klar. Davon hängt der Abzug für die Säule 3a"
                            + " ab.",
                    NOT_FULLY_PAID,
                    "Kein Abzug für den Einkauf: Der ordentliche Beitrag erreicht den Grenzbetrag"
                            + " nicht.",
                    PURCHASE_YEAR,
                    "Das Jahr der Beitragslücke fehlt oder passt nicht. Ein Einkauf gilt für ein"
                            + " früheres Jahr ab 2025.",
                    GAP_NOT_PROVEN,
                    "Nicht geprüft: Höhe der Beitragslücke, Einkommen in jenem Jahr und kein Bezug"
                            + " von Altersleistungen.",
                    COUNTED_TWICE,
                    "Möglicherweise doppelt: Auch der Lohnausweis zeigt einen Einkauf (Ziffer"
                            + " 10.2).",
                    WITHDRAWAL,
                    "Nicht geprüft: Ein Kapitalbezug innerhalb von drei Jahren schliesst den Abzug"
                            + " aus.",
                    "ch-zh-tax.step.pillar3a_full",
                    "Ordentlicher Beitrag an die Säule 3a, verglichen mit dem Grenzbetrag");

    private PensionTexts() {}
}
