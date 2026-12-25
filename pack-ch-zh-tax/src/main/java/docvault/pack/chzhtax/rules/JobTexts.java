package docvault.pack.chzhtax.rules;

import java.util.Map;

/** The German texts of the notes and steps of the rules C07 to C09. */
final class JobTexts {

    static final Map<String, String> GERMAN =
            Map.ofEntries(
                    text(
                            "note.certificate_unclear",
                            "Der Lohnausweis des Haupterwerbs fehlt oder ist nicht"
                                    + " klar. Bitte Person, Nebenerwerb und die Felder F und"
                                    + " G prüfen."),
                    text(
                            "note.travel_free",
                            "Feld F des Lohnausweises ist angekreuzt: kein Abzug für Fahrkosten."),
                    text(
                            "note.travel_ticket",
                            "Bitte die Kosten des Abonnements prüfen: Beleg und"
                                    + " Eingaben passen nicht zusammen, oder der Betrag ist"
                                    + " nicht brauchbar."),
                    text(
                            "note.travel_days",
                            "Mehr Arbeitstage als üblich. Bitte die Zahl der Tage prüfen."),
                    text(
                            "note.meal_and_shift",
                            "Ein Tag zählt nur einmal: für Verpflegung oder für"
                                    + " Schichtarbeit. Bitte die Tage prüfen."),
                    text("step.travel_ticket", "Kosten des Abonnements nach den Belegen"),
                    text("step.travel_ticket_own", "Kosten des Abonnements nach Ihrer Eingabe"),
                    text("step.travel_bicycle", "Pauschale für Fahrrad oder Kleinmotorrad"),
                    text(
                            "step.travel_by_km",
                            "Arbeitstage x Kilometer pro Tag x Ansatz, mit der"
                                    + " üblichen Zahl der Tage zum Vergleich"),
                    text("step.travel_free", "Feld F des Lohnausweises: keine Fahrkosten"),
                    text("step.travel_sum", "Summe der Fahrkosten"),
                    text("step.meal_days", "Tage mit auswärtiger Verpflegung x Ansatz pro Tag"),
                    text("step.shift_days", "Tage mit Schicht- oder Nachtarbeit x Ansatz pro Tag"),
                    text(
                            "step.meal_and_shift",
                            "Verpflegung und Schichtarbeit zusammen, zum Vergleich"
                                    + " mit den Arbeitstagen und der Jahresgrenze"),
                    text("step.year_limit", "Höchstens der Abzug für ein Jahr"),
                    text("step.round_francs", "Auf ganze Franken gerundet"));

    private JobTexts() {}

    private static Map.Entry<String, String> text(String shortKey, String text) {
        return Map.entry("ch-zh-tax." + shortKey, text);
    }
}
