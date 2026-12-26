package docvault.pack.chzhtax.rules;

import java.util.Map;

/** The notes of the rules C27 to C29 and C32, and the German texts of these rules. */
final class HealthTexts {

    static final String REFUND_MISSING = "ch-zh-tax.note.health_refund_missing";
    static final String REFUND_HIGHER = "ch-zh-tax.note.health_refund_higher";
    static final String NOT_ALLOWED = "ch-zh-tax.note.health_not_allowed";
    static final String OTHER_YEAR = "ch-zh-tax.note.health_other_year";
    static final String NO_NET_INCOME = "ch-zh-tax.note.net_income_missing";
    static final String CHARITY = "ch-zh-tax.note.charity_donation";

    static final Map<String, String> GERMAN =
            Map.ofEntries(
                    Map.entry(
                            REFUND_MISSING,
                            "Auf einer Rechnung fehlt, was die Krankenkasse"
                                    + " zurückbezahlt hat. Den Betrag finden Sie auf der"
                                    + " Leistungsabrechnung Ihrer Krankenkasse. Ergänzen Sie ihn"
                                    + " bei der Rechnung. Hat sie nichts bezahlt, geben Sie 0"
                                    + " ein."),
                    Map.entry(
                            REFUND_HIGHER,
                            "Die Vergütung ist höher als die Kosten. Bitte beide"
                                    + " Beträge prüfen."),
                    Map.entry(
                            NOT_ALLOWED,
                            "Nicht geprüft: Kein Abzug zum Beispiel für Fitness,"
                                    + " Wellness, Schönheitsbehandlungen und die meisten"
                                    + " Fahrkosten."),
                    Map.entry(
                            OTHER_YEAR,
                            "Das Datum eines Papiers liegt nicht im Steuerjahr. Bitte"
                                    + " prüfen, ob es hierher gehört."),
                    Map.entry(
                            NO_NET_INCOME,
                            "Das Einkommen, von dem diese Zeile abhängt, fehlt noch."),
                    Map.entry(
                            CHARITY,
                            "Nicht geprüft: Die Organisation muss ihren Sitz in der"
                                    + " Schweiz haben und wegen öffentlicher oder gemeinnütziger"
                                    + " Zwecke steuerbefreit sein."),
                    Map.entry("ch-zh-tax.step.health_net", "Aufwendungen abzüglich Vergütungen"),
                    Map.entry(
                            "ch-zh-tax.step.health_own_share",
                            "Selbstbehalt: Anteil vom Nettoeinkommen"),
                    Map.entry(
                            "ch-zh-tax.step.health_deduction",
                            "Auslagen abzüglich Selbstbehalt, nicht unter 0"),
                    Map.entry(
                            "ch-zh-tax.step.donation_below_min",
                            "Unter dem Mindestbetrag gibt es keinen Abzug"),
                    Map.entry(
                            "ch-zh-tax.step.donation_limit",
                            "Grenzbetrag: Anteil vom Nettoeinkommen"),
                    Map.entry(
                            "ch-zh-tax.step.net_income_less",
                            "Nettoeinkommen abzüglich Krankheitskosten und Zuwendungen"),
                    Map.entry(
                            "ch-zh-tax.step.taxable_income",
                            "Reineinkommen abzüglich steuerfreier Beträge, nicht unter" + " 0"));

    private HealthTexts() {}
}
