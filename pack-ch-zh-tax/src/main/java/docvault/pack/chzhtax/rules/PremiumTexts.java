package docvault.pack.chzhtax.rules;

import java.util.Map;

/** The notes of the rules C16 to C18, and the German texts of these rules. */
final class PremiumTexts {

    static final String REDUCTION = "ch-zh-tax.note.premium_reduction";
    static final String REDUCTION_HIGH = "ch-zh-tax.note.premium_reduction_high";
    static final String FUND_CONTRADICTS = "ch-zh-tax.note.premium_fund_contradicts";
    static final String CHILDREN = "ch-zh-tax.note.premium_children";
    static final String SUPPORTED = "ch-zh-tax.note.premium_supported";

    static final String KIND = "ch-zh-tax.note.premium_kind";
    static final String AMOUNT = "ch-zh-tax.note.premium_amount";
    static final String PERSON = "ch-zh-tax.note.premium_person";
    static final String INTEREST = "ch-zh-tax.note.premium_interest";

    static final Map<String, String> GERMAN =
            Map.ofEntries(
                    Map.entry(
                            REDUCTION,
                            "Die Prämienverbilligung ist nicht klar: Ihr Betrag fehlt, oder der"
                                    + " Beleg sagt nicht, ob sie schon berücksichtigt ist."),
                    Map.entry(
                            REDUCTION_HIGH,
                            "Die Prämienverbilligung ist höher als die bezahlten Prämien."),
                    Map.entry(
                            FUND_CONTRADICTS,
                            "Prüfen: Ein Beleg oder Ihre Eingabe zeigt Beiträge an die 2. Säule"
                                    + " oder die Säule 3a, Ihre Antwort ist Nein."),
                    Map.entry(
                            CHILDREN,
                            "Der Kinderabzug passt zu keiner Zahl von Kindern. Davon hängt der"
                                    + " maximale Abzug ab."),
                    Map.entry(
                            SUPPORTED,
                            "Nicht klar, für wie viele Personen der Abzug für unterstützte Personen"
                                    + " gilt. Davon hängt der maximale Abzug ab."),
                    Map.entry("ch-zh-tax.step.transfer", "Übertrag aus dem Formular"),
                    Map.entry(
                            "ch-zh-tax.step.premium_base",
                            "Maximaler Abzug ohne Kinder und unterstützte Personen"),
                    Map.entry(
                            "ch-zh-tax.step.premium_child",
                            "Zusätzlicher Abzug im Verhältnis zum Kinderabzug"),
                    Map.entry(
                            "ch-zh-tax.step.premium_supported",
                            "Zusätzlicher Abzug für eine unterstützte Person"),
                    Map.entry(
                            KIND,
                            "Auf einer Prämienrechnung fehlt die Art der Versicherung, oder niemand"
                                    + " hat sie geprüft: Unfall oder Leben."),
                    Map.entry(
                            AMOUNT,
                            "Auf einem Beleg fehlt der Betrag der Prämie. Ohne ihn wäre die Summe"
                                    + " zu tief."),
                    Map.entry(
                            PERSON,
                            "Prüfen: Ein Beleg nennt eine Person, die nicht in dieser"
                                    + " Steuererklärung steht oder für die kein Abzug besteht."),
                    Map.entry(
                            INTEREST,
                            "Ein Bankbeleg oder Ihre Eingabe zeigt Erträge, aber nicht, wie viel"
                                    + " davon Zinsen von Sparkapitalien sind. Bitte prüfen und den"
                                    + " Betrag selbst eingeben."));

    private PremiumTexts() {}
}
