package docvault.pack.chzhtax.rules;

import java.util.Map;

/** The notes of the rules C16 to C18, and the German texts of these rules. */
final class PremiumTexts {

    static final String REDUCTION = "ch-zh-tax.note.premium_reduction";
    static final String REDUCTION_HIGH = "ch-zh-tax.note.premium_reduction_high";
    static final String FUND_CONTRADICTS = "ch-zh-tax.note.premium_fund_contradicts";
    static final String CHILDREN = "ch-zh-tax.note.premium_children";
    static final String SUPPORTED = "ch-zh-tax.note.premium_supported";

    static final Map<String, String> GERMAN =
            Map.of(
                    REDUCTION,
                    "Die Prämienverbilligung ist nicht klar: Ihr Betrag fehlt, oder der Beleg sagt"
                            + " nicht, ob sie schon berücksichtigt ist.",
                    REDUCTION_HIGH,
                    "Die Prämienverbilligung ist höher als die bezahlten Prämien.",
                    FUND_CONTRADICTS,
                    "Prüfen: Ein Beleg zeigt Beiträge an die 2. Säule oder die Säule 3a, Ihre"
                            + " Antwort ist Nein.",
                    CHILDREN,
                    "Der Kinderabzug passt zu keiner Zahl von Kindern. Davon hängt der maximale"
                            + " Abzug ab.",
                    SUPPORTED,
                    "Nicht klar, für wie viele Personen der Abzug für unterstützte Personen gilt."
                            + " Davon hängt der maximale Abzug ab.",
                    "ch-zh-tax.step.subtract",
                    "Differenz",
                    "ch-zh-tax.step.transfer",
                    "Übertrag aus dem Formular",
                    "ch-zh-tax.step.premium_base",
                    "Maximaler Abzug ohne Kinder und unterstützte Personen",
                    "ch-zh-tax.step.premium_child",
                    "Zusätzlicher Abzug im Verhältnis zum Kinderabzug",
                    "ch-zh-tax.step.premium_supported",
                    "Zusätzlicher Abzug für eine unterstützte Person");

    private PremiumTexts() {}
}
