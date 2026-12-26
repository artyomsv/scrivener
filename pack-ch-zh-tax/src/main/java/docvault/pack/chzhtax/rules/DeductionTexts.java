package docvault.pack.chzhtax.rules;

import java.util.Map;

/** The notes of the rules C21 and C22, and the German texts of these rules. */
final class DeductionTexts {

    static final String FLAT = "ch-zh-tax.note.asset_costs_flat";
    static final String ACTUAL = "ch-zh-tax.note.asset_costs_actual";
    static final String CHOSEN_ZERO = "ch-zh-tax.note.asset_costs_zero";
    static final String PARTY = "ch-zh-tax.note.party_donation";

    static final Map<String, String> GERMAN =
            Map.of(
                    FLAT,
                    "Die Pauschale gilt nur für Wertschriften, die Dritte"
                            + " verwalten, ohne Bankguthaben und Darlehen. Importieren Sie"
                            + " den eSteuerauszug? Dann sind seine Kosten schon im Formular:"
                            + " nicht nochmals eintippen.",
                    ACTUAL,
                    "Effektive Kosten: Sie müssen Zahlung und Abzugsfähigkeit"
                            + " voll nachweisen. Importieren Sie den eSteuerauszug? Dann"
                            + " sind seine Kosten schon im Formular: nicht nochmals"
                            + " eintippen.",
                    CHOSEN_ZERO,
                    "Die gewählte Art ergibt 0, die andere nicht. Bitte Ihre Wahl" + " prüfen.",
                    PARTY,
                    "Nicht geprüft: Die Partei muss im Parteienregister des"
                            + " Bundes stehen, in einem kantonalen Parlament vertreten sein"
                            + " oder in einem Kanton 3 % der Stimmen erreicht haben.",
                    "ch-zh-tax.own.asset_cost_kind",
                    "Kosten der Vermögensverwaltung: Pauschale oder effektive" + " Kosten",
                    "ch-zh-tax.step.asset_cost_base",
                    "Steuerwert der Wertschriften",
                    "ch-zh-tax.step.asset_cost_flat",
                    "Pauschale vom Steuerwert, höchstens der Grenzbetrag",
                    "ch-zh-tax.step.asset_cost_actual",
                    "Effektive Kosten nach den Belegen");

    private DeductionTexts() {}
}
