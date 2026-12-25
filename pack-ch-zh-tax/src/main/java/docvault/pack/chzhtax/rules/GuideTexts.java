package docvault.pack.chzhtax.rules;

import java.util.Map;

/** The German texts of the own entries, notes and steps. T-PAC-08 compares them with the UI. */
final class GuideTexts {

    static final Map<String, String> GERMAN =
            Map.ofEntries(
                    text("own.person1", "Person 1 der Steuererklärung"),
                    text("own.full_year_zurich", "Das ganze Jahr im Kanton Zürich steuerpflichtig"),
                    text("own.pension_fund_p1", "Zahlt Beiträge an die 2. Säule (Person 1)"),
                    text("own.pension_fund_p2", "Zahlt Beiträge an die 2. Säule (Person 2)"),
                    text("own.travel_kind_p1", "Verkehrsmittel für den Arbeitsweg (Person 1)"),
                    text("own.travel_kind_p2", "Verkehrsmittel für den Arbeitsweg (Person 2)"),
                    text(
                            "own.travel_ticket_cost_p1",
                            "Kosten des Abonnements für den Arbeitsweg (Person 1)"),
                    text(
                            "own.travel_ticket_cost_p2",
                            "Kosten des Abonnements für den Arbeitsweg (Person 2)"),
                    text("own.travel_days_p1", "Tage mit Arbeitsweg, ohne Homeoffice (Person 1)"),
                    text("own.travel_days_p2", "Tage mit Arbeitsweg, ohne Homeoffice (Person 2)"),
                    text(
                            "own.travel_km_per_day_p1",
                            "Kilometer pro Tag, hin und zurück (Person 1)"),
                    text(
                            "own.travel_km_per_day_p2",
                            "Kilometer pro Tag, hin und zurück (Person 2)"),
                    text("own.travel_reason_p1", "Grund für das private Motorfahrzeug (Person 1)"),
                    text("own.travel_reason_p2", "Grund für das private Motorfahrzeug (Person 2)"),
                    text("own.meal_days_p1", "Tage mit auswärtiger Verpflegung (Person 1)"),
                    text("own.meal_days_p2", "Tage mit auswärtiger Verpflegung (Person 2)"),
                    text("own.shift_days_p1", "Tage mit Schicht- oder Nachtarbeit (Person 1)"),
                    text("own.shift_days_p2", "Tage mit Schicht- oder Nachtarbeit (Person 2)"),
                    text("own.job_costs_actual_p1", "Effektive übrige Berufskosten (Person 1)"),
                    text("own.job_costs_actual_p2", "Effektive übrige Berufskosten (Person 2)"),
                    text(
                            "own.side_job_costs_actual_p1",
                            "Effektive Kosten des Nebenerwerbs (Person 1)"),
                    text(
                            "own.side_job_costs_actual_p2",
                            "Effektive Kosten des Nebenerwerbs (Person 2)"),
                    text(
                            "own.earned_income_other_p1",
                            "Erwerbseinkommen ohne Lohnausweis (Person 1)"),
                    text(
                            "own.earned_income_other_p2",
                            "Erwerbseinkommen ohne Lohnausweis (Person 2)"),
                    text(
                            "own.education_allowed_p1",
                            "Bedingungen für den Abzug der Weiterbildung erfüllt (Person 1)"),
                    text(
                            "own.education_allowed_p2",
                            "Bedingungen für den Abzug der Weiterbildung erfüllt (Person 2)"),
                    text("own.adult_children_in_education", "Volljährige Kinder in Erstausbildung"),
                    text("own.children_outside_household", "Kinder ausserhalb des Haushalts"),
                    text("own.shared_custody", "Geteilte Obhut für ein Kind"),
                    text("own.cash_and_metals", "Wert von Bargeld, Gold und Edelmetallen"),
                    text("own.vehicle_value", "Wert der Motorfahrzeuge"),
                    text("own.other_assets", "Wert der übrigen Vermögenswerte"),
                    text("own.complete_income", "Keine weiteren Einkünfte"),
                    text("own.complete_deductions", "Keine weiteren Abzüge"),
                    text("own.complete_assets", "Keine weiteren Vermögenswerte"),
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
                    text("step.round_francs", "Auf ganze Franken gerundet"),
                    text(
                            "note.own_entry_used",
                            "Ihre Eingabe gilt. Die Berechnung steht in den Schritten."),
                    text("note.own_entry_only", "Ihre Eingabe, ohne Berechnung."),
                    text("note.answer_missing", "Für diese Zeile fehlt eine Antwort."),
                    text(
                            "note.part_year",
                            "Nicht unterstützt: Steuerpflicht nur für einen Teil des Jahres in"
                                    + " Zürich."),
                    text("step.own_entry", "Ihre Eingabe"));

    private GuideTexts() {}

    private static Map.Entry<String, String> text(String shortKey, String text) {
        return Map.entry("ch-zh-tax." + shortKey, text);
    }
}
