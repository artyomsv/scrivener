package docvault.pack.chzhtax.rules;

import java.util.HashMap;
import java.util.Map;

/** The keys and German texts of the rules C04, C05 and C33 to C35. */
final class AssetTexts {

    static final String STEP = "ch-zh-tax.step.";

    static final String VALUE_MISSING = "ch-zh-tax.note.list_value_missing";
    static final String NOT_FRANCS = "ch-zh-tax.note.list_not_francs";
    static final String NEGATIVE = "ch-zh-tax.note.list_negative";
    static final String TOTAL_TWICE = "ch-zh-tax.note.list_total_twice";
    static final String TAX_UNCLEAR = "ch-zh-tax.note.list_tax_unclear";
    static final String OTHER_OWNER = "ch-zh-tax.note.list_other_owner";
    static final String LIST_OPEN = "ch-zh-tax.note.list_open";
    static final String CLAIM_DIFFERS = "ch-zh-tax.note.claim_differs";
    static final String DEBTS_ABOVE_ASSETS = "ch-zh-tax.note.debts_above_assets";

    static final Map<String, String> GERMAN = german();

    private AssetTexts() {}

    private static Map<String, String> german() {
        Map<String, String> texts = new HashMap<>();
        for (ListColumn column : ListColumn.values()) {
            texts.put(column.line().nameKey(), column.line().name());
        }
        texts.put(VALUE_MISSING, "Auf einem Papier fehlt ein Betrag, den diese Zeile braucht.");
        texts.put(NOT_FRANCS, "Ein Betrag ist nicht in Franken angegeben. Bitte prüfen.");
        texts.put(NEGATIVE, "Ein Betrag ist negativ. Bitte prüfen, ob er hierher gehört.");
        texts.put(TOTAL_TWICE, "Das gleiche Total steht mehrmals auf dem Papier. Bitte prüfen.");
        texts.put(
                TAX_UNCLEAR,
                "Nicht klar ist, von welchem Zins die Verrechnungssteuer abgezogen wurde.");
        texts.put(
                OTHER_OWNER,
                "Dieses Papier gehört vielleicht nicht in diese Steuererklärung. Bitte prüfen, wem"
                        + " es gehört.");
        texts.put(LIST_OPEN, "Ein Eintrag der Liste hat noch keinen klaren Betrag.");
        texts.put(
                CLAIM_DIFFERS,
                "Die Verrechnungssteuer auf den Papieren passt nicht zum Bruttoertrag A. Bitte"
                        + " prüfen.");
        texts.put(
                DEBTS_ABOVE_ASSETS,
                "Die Schulden sind höher als die Vermögenswerte. Bitte prüfen, was das Formular"
                        + " hier verlangt.");
        texts.put(STEP + "add_amounts", "Summe");
        texts.put(STEP + "round_to_francs", "Auf ganze Franken gerundet");
        texts.put(STEP + "round_to_five_rappen", "Auf 5 Rappen gerundet");
        texts.put(STEP + "share_of_income_a", "Anteil vom Bruttoertrag A");
        texts.put(STEP + "assets_less_debts", "Vermögenswerte abzüglich Schulden");
        return Map.copyOf(texts);
    }
}
