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
                    text(
                            "own.shared_custody",
                            "Geteilte Obhut mit einem Elternteil ausserhalb dieser"
                                    + " Steuererklärung"),
                    text(
                            "own.childcare_allowed",
                            "Kinderbetreuung nur wegen Arbeit, Ausbildung oder"
                                    + " Erwerbsunfähigkeit"),
                    text("own.cash_and_metals", "Wert von Bargeld, Gold und Edelmetallen"),
                    text("own.vehicle_value", "Wert der Motorfahrzeuge"),
                    text("own.other_assets", "Wert der übrigen Vermögenswerte"),
                    text("own.complete_income", "Keine weiteren Einkünfte"),
                    text("own.complete_deductions", "Keine weiteren Abzüge"),
                    text("own.complete_assets", "Keine weiteren Vermögenswerte"),
                    text(
                            "note.childcare_child",
                            "Prüfen: Der Beleg sagt nicht, für welches Kind ein Betrag ist."),
                    text(
                            "note.childcare_values",
                            "Prüfen: Im Betreuungsbeleg fehlt eine Angabe, oder zwei Angaben"
                                    + " passen nicht zusammen."),
                    text(
                            "note.childcare_age",
                            "Prüfen: Ein Kind erreicht in diesem Jahr die Altersgrenze. Nur die"
                                    + " Kosten vor dem Geburtstag zählen."),
                    text(
                            "note.childcare_flat",
                            "Prüfen: Der Beleg nennt nur eine Pauschale. Für diesen Fall gibt"
                                    + " es hier keine Regel."),
                    text(
                            "note.child_birth_year",
                            "Prüfen: Das Geburtsjahr eines Kindes fehlt oder passt nicht zum"
                                    + " Steuerjahr."),
                    text(
                            "note.adult_children",
                            "Prüfen: Es sind mehr volljährige Kinder in Erstausbildung"
                                    + " angegeben als erfasst."),
                    text(
                            "step.childcare_cost",
                            "Betreuungskosten eines Belegs ohne Verpflegung und Beiträge"
                                    + " Dritter"),
                    text(
                            "step.childcare_cost_flat",
                            "Pauschale Betreuungskosten eines Belegs ohne Lebenshaltungskosten"),
                    text(
                            "step.childcare_child",
                            "Betreuungskosten eines Kindes, begrenzt auf den Höchstbetrag"),
                    text("step.childcare_sum", "Summe der Betreuungskosten aller Kinder"),
                    text("step.childcare_rounded", "Betreuungskosten, auf ganze Franken gerundet"),
                    text("step.child_deduction", "Zahl der Kinder mal Kinderabzug"),
                    text("step.couple_deduction", "Fester Abzug für Ehegatten"),
                    text(
                            "note.own_entry_used",
                            "Ihre Eingabe gilt. Die Berechnung steht in den Schritten."),
                    text("note.own_entry_only", "Ihre Eingabe, ohne Berechnung."),
                    text(
                            "note.topic_unclear",
                            "Prüfen: Das Thema eines Belegs ist nicht sicher. Der Beleg kann diese"
                                    + " Zeile ändern. Prüfen Sie den Beleg. Er braucht genau ein"
                                    + " geprüftes Thema."),
                    text(
                            "note.topic_unknown",
                            "Prüfen: Die App kennt das geprüfte Thema eines Belegs nicht. Der Beleg"
                                    + " kann diese Zeile ändern. Wählen Sie ein anderes Thema für"
                                    + " diesen Beleg. Passt keines, ändern Sie den Typ des"
                                    + " Dokuments."),
                    text("note.answer_missing", "Für diese Zeile fehlt eine Antwort."),
                    text(
                            "note.paper_twice",
                            "Prüfen: Zwei Belege desselben Ausstellers oder zwei Beträge auf einem"
                                    + " Beleg können dasselbe Geld zeigen, zum Beispiel für das Jahr"
                                    + " und für einen Monat. Es wäre dann doppelt gezählt. Der zweite"
                                    + " Beleg kann auch bei einer anderen Zeile oder Person stehen."
                                    + " Zwei ähnliche Namen oder eine Abkürzung können dieselbe Bank"
                                    + " oder Versicherung sein. Steht auf einem Beleg ein Teil neben"
                                    + " seinem Total, zählt nur das Total. Sind es auf einem Beleg zwei"
                                    + " Zahlungen, zählt ihre Summe."),
                    text(
                            "note.part_missing",
                            "Eine andere Zeile, die es hier braucht, hat noch keinen Betrag."),
                    text(
                            "note.part_year",
                            "Nicht unterstützt: Steuerpflicht nur für einen Teil des Jahres in"
                                    + " Zürich."),
                    text("step.own_entry", "Ihre Eingabe"),
                    text("step.sum", "Summe"),
                    text("step.percent", "Anteil in Prozent"),
                    text("step.min", "Der kleinste dieser Beträge"),
                    text("step.round", "Auf ganze Franken gerundet"));

    private GuideTexts() {}

    private static Map.Entry<String, String> text(String shortKey, String text) {
        return Map.entry("ch-zh-tax." + shortKey, text);
    }
}
