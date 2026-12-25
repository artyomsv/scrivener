package docvault.pack.chzhtax.rules;

/**
 * The forms 340, 360, 365 and 367 for 2026 and the forms 355 and 370 of 2020, which have no year.
 * Numbers, names and codes were read there on 25.12.2026.
 */
final class SubForms2026 {

    private static final String TRAVEL = "Fahrkosten zwischen Wohn- und Arbeitsstätte";
    private static final String MEALS = "Mehrkosten der Verpflegung";
    private static final String OTHER_COSTS =
            "Übrige für die Ausübung des Berufes erforderliche Kosten";
    private static final String SIDE_JOB = "Auslagen bei Nebenerwerb";
    private static final String PREMIUMS = "Versicherungsprämien und Zinsen von Sparkapitalien";
    private static final String PAID_BY_OTHERS = "Beitrag Arbeitgeber oder weiterer Stellen";

    private SubForms2026() {}

    /** The back of form 360 has the same lines for person 2. Each code is 20 higher there. */
    static FormSection jobCosts() {
        SectionBuilder section = new SectionBuilder("job_costs", "Formular 360 Berufsauslagen");
        jobCosts(section, " - Person 1", 200, "2860");
        jobCosts(section, " - Person 2", 220, "2861");
        return section.build();
    }

    private static void jobCosts(
            SectionBuilder section, String person, int base, String weeklyStay) {
        section.two(
                        "1.1",
                        code(base, 1),
                        "Abonnementkosten für öffentliche Verkehrsmittel" + person)
                .two(
                        "1.2",
                        code(base, 2),
                        "Fahrrad, Kleinmotorrad (gelbes Kontrollschild)" + person)
                .two("1.3", code(base, 4), "Auto, Motorrad (weisses Kontrollschild)" + person)
                .two("1", code(base, 5), TRAVEL + ", Zwischentotal" + person)
                .two("2.1", code(base, 6), MEALS + ", durch den Arbeitgeber verbilligt" + person)
                .two("2.1", code(base, 8), MEALS + ", voll zu Lasten des Arbeitnehmers" + person)
                .two("2.2", code(base, 10), MEALS + ", Schicht- / Nachtarbeit" + person)
                .two("3", code(base, 12), OTHER_COSTS + ", pauschal" + person)
                .two("3", code(base, 13), OTHER_COSTS + ", effektiv" + person)
                .openTwo("4", weeklyStay, "Mehrkosten bei auswärtigem Wochenaufenthalt" + person)
                .two("5", code(base, 16), SIDE_JOB + ", pauschal" + person)
                .two("5", code(base, 17), SIDE_JOB + ", effektiv" + person)
                .two("6", code(base, 20), "Total der Berufsauslagen" + person);
    }

    private static String code(int base, int line) {
        return String.valueOf(base + line);
    }

    static FormSection premiums() {
        String supported = "Zusätzlicher Abzug für jede unterstützungsbed. Person";
        return new SectionBuilder("premiums", "Formular 365 Versicherungsprämien")
                .one("A.1", "601", "Private Krankenversicherungsprämien")
                .one("A.2", "602", "Private Unfallversicherungsprämien")
                .one("A.3", "603", "Private Lebens- und Rentenversicherungsprämien")
                .one("A.4", "604", "Zinsen von Sparkapitalien")
                .one("A.5", "607", "Zwischentotal")
                .one("A.6", "605", "Abzüglich erhaltene Prämienverbilligungen")
                .one("A", "606", "Total bezahlte " + PREMIUMS)
                .two("B.1", "611", "Maximaler Abzug für Verheiratete")
                .two("B.2", "612", "Maximaler Abzug, übrige Steuerpflichtige")
                .two("B.3", "613", "Zusätzlicher Abzug für jedes Kind")
                .only(Column.STATE, "B.3", "614", supported)
                .only(Column.FEDERAL, "B.3", "615", supported)
                .two("B", "616", "Total der Abzüge für " + PREMIUMS)
                .two("C", "270", "Abzug, der niedrigere Betrag: (A) oder (B)")
                .build();
    }

    /** This form has no numbers. */
    static FormSection education() {
        return new SectionBuilder(
                        "education", "Formular 367 Berufsorientierte Aus- und Weiterbildungskosten")
                .one("", "2900", "Total der Kosten - Person 1")
                .one("", "2903", "Total der Kosten - Person 2")
                .one("", "2901", PAID_BY_OTHERS + " - Person 1")
                .one("", "2904", PAID_BY_OTHERS + " - Person 2")
                .one("", "2902", "Selbstgetragene Kosten - Person 1")
                .one("", "2905", "Selbstgetragene Kosten - Person 2")
                .two("", "2920", "Zulässiger Abzug - Person 1")
                .two("", "2921", "Zulässiger Abzug - Person 2")
                .two("", "292", "Zulässiger Abzug, zu übertragen in die Steuererklärung")
                .build();
    }

    static FormSection securities() {
        return new SectionBuilder(
                        "securities", "Formular 340 Wertschriften- und Guthabenverzeichnis")
                .one("", "400", "Total Steuerwert")
                .one("", "539", "Zwischentotal Bruttoerträge A, Werte mit Verrechnungssteuerabzug")
                .one("", "542", "Zwischentotal Bruttoerträge B, Werte ohne Verrechnungssteuerabzug")
                .one("", "150", "Total Bruttoertrag A+B")
                .one("", "540", "Ihr Verrechnungssteueranspruch")
                .build();
    }

    static FormSection debts() {
        return new SectionBuilder("debts", "Formular 355 Schuldenverzeichnis")
                .one("", "3200", "Total Privatschulden")
                .one("", "3201", "Total private Schuldzinsen")
                .build();
    }

    static FormSection health() {
        return new SectionBuilder(
                        "health", "Formular 370 Aufstellung über Krankheits- und Unfallkosten")
                .one("A.1", "300", "Selbstbehalt gemäss Abrechnung Krankenkasse und Versicherung")
                .one("A.2", "301", "Arzt und vom Arzt verordnete Medikamente")
                .one("A.3", "302", "Zahnarztkosten")
                .one("A.4", "303", "Pflegepersonal (entgeltliche Leistungen von Drittpersonen)")
                .one("A.5", "304", "Kosten für Aufenthalt in Spitälern und Heilstätten usw.")
                .one("A.6", "305", "Ärztlich verordnete Therapien, Kuraufenthalte usw.")
                .one("A.7", "307", "Weitere Aufwendungen")
                .one("A", "317", "Total der Aufwendungen")
                .one("B.1", "308", "Vergütungen Dritter: Krankenkasse / Versicherungen")
                .openOne("B.2", "311", "Anteil Lebenshaltungskosten (z.B. Ernährung)")
                .openOne("B.3", "312", "Vergütungen Dritter")
                .one("B", "318", "Total der Vergütungen Dritter")
                .one("C", "314", "Total der Auslagen")
                .openOne("D", "315", "Pauschale")
                .two("E", "313", "Total der Auslagen (C und/oder D)")
                .two("E", "319", "Abzüglich Selbstbehalt")
                .two("E", "320", "Abzug")
                .build();
    }
}
