package docvault.pack.chzhtax.rules;

import java.util.Map;

/** The notes about the way of a bank paper into ZHprivateTax, and the German texts. */
final class BankTexts {

    static final String IMPORT = "ch-zh-tax.note.bank_import";
    static final String IMPORTED_DEBT = "ch-zh-tax.note.bank_imported_debt";
    static final String IMPORTED_COSTS = "ch-zh-tax.note.bank_imported_costs";
    static final String COMPARE = "ch-zh-tax.note.bank_compare";
    static final String DEPOT_TOTAL = "ch-zh-tax.note.bank_depot_total";
    static final String ACCOUNT = "ch-zh-tax.note.bank_account";
    static final String UNCLEAR = "ch-zh-tax.note.bank_unclear";

    static final Map<String, String> GERMAN =
            Map.of(
                    IMPORT,
                    "Importieren Sie dieses PDF in ZHprivateTax. Tippen Sie nichts ab. Vergleichen"
                            + " Sie nach dem Import diesen Betrag.",
                    IMPORTED_DEBT,
                    "Prüfen Sie nach dem Import des eSteuerauszugs, ob die Schuld und ihre"
                            + " Zinsen schon in ZHprivateTax stehen. Tippen Sie nur ein, was fehlt.",
                    IMPORTED_COSTS,
                    "Prüfen Sie nach dem Import des eSteuerauszugs, ob diese Kosten schon in"
                            + " ZHprivateTax stehen. Tippen Sie sie nur ein, wenn sie fehlen.",
                    COMPARE,
                    "Darin ist ein eSteuerauszug. Vergleichen Sie dieses Total nach dem Import in"
                            + " ZHprivateTax.",
                    DEPOT_TOTAL,
                    "Steuerauszug ohne Barcode: Erfassen Sie nur das Total des Depots, mit der"
                            + " Wertschriftenart «Depot/Steuerauszug». Laden Sie den vollständigen"
                            + " Auszug als Beleg hoch.",
                    ACCOUNT,
                    "Zinsausweis: Erfassen Sie dieses Konto als eine eigene Zeile.",
                    UNCLEAR,
                    "Es ist offen, ob dieses Papier ein eSteuerauszug mit Barcode-Seiten ist. Bitte"
                            + " prüfen oder ergänzen Sie das Feld «eSteuerauszug».");

    private BankTexts() {}
}
