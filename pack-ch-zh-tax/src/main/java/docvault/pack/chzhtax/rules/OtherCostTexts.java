package docvault.pack.chzhtax.rules;

import java.util.Map;

/** The notes of the rules C10 to C12, and the German texts of these rules. */
final class OtherCostTexts {

    static final String ABOVE_SALARY = "ch-zh-tax.note.job_costs_above_salary";
    static final String PART_TIME = "ch-zh-tax.note.job_costs_part_time";
    static final String PROOF = "ch-zh-tax.note.job_costs_proof";
    static final String NO_COSTS = "ch-zh-tax.note.job_costs_zero";
    static final String FLAT_AND_ACTUAL = "ch-zh-tax.note.job_costs_flat_and_actual";

    static final Map<String, String> GERMAN =
            Map.of(
                    ABOVE_SALARY,
                    "Pauschale oder Kosten sind höher als der Lohn dieser"
                            + " Tätigkeit, oder der Lohn fehlt. Bitte prüfen.",
                    PART_TIME,
                    "Die Pauschale ist ungekürzt. Bei Teilzeitarbeit oder Arbeit nur"
                            + " in einem Teil des Jahres ist sie bei der Bundessteuer angemessen"
                            + " zu kürzen, beim Kanton ist es offen. Bitte die Frage zur"
                            + " Teilzeitarbeit beantworten und die Lohnperiode prüfen.",
                    PROOF,
                    "Effektive Kosten: Sie müssen alle Kosten nachweisen und eine"
                            + " Aufstellung beilegen. Die Schritte zeigen auch die Pauschale.",
                    NO_COSTS,
                    "Ihre effektiven Kosten sind 0. Damit entfällt auch die Pauschale."
                            + " Bitte prüfen oder die Eingabe löschen.",
                    FLAT_AND_ACTUAL,
                    "Pauschale und effektive Kosten stehen beide im Formular. Nur"
                            + " eines von beiden zählt.",
                    "ch-zh-tax.own.part_time_p1",
                    "Haben Sie im Haupterwerb Teilzeit gearbeitet? (Person 1)",
                    "ch-zh-tax.own.part_time_p2",
                    "Haben Sie im Haupterwerb Teilzeit gearbeitet? (Person 2)",
                    "ch-zh-tax.step.job_costs_share",
                    "Prozentsatz vom Lohn dieser Tätigkeit",
                    "ch-zh-tax.step.job_costs_flat",
                    "Pauschale, mindestens und höchstens",
                    "ch-zh-tax.step.job_costs_actual",
                    "Effektive Kosten nach Ihrer Eingabe");

    private OtherCostTexts() {}
}
