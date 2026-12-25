package docvault.pack.chzhtax.rules;

import java.util.List;

/**
 * The sections of the return for 2026 (docs/spec/07, 10.2). Numbers, names and codes were read on
 * 25.12.2026 in form 300 for 2026. A line that prints only "Person 1" has the words of its heading.
 */
final class Form2026 {

    private static final String P1 = " - Person 1";
    private static final String P2 = " - Person 2";

    private static final String SELF_EMPLOYED = "Einkünfte aus selbständiger Erwerbstätigkeit, ";
    private static final String UNEMPLOYED =
            "Erwerbsausfallentschädigungen aus Arbeitslosenversicherung";
    private static final String ALLOWANCES =
            "Kinder- und Familienzulagen, Mutterschaftsentschädigungen, Taggelder";
    private static final String JOB_COSTS = "Berufsauslagen bei unselbständiger Erwerbstätigkeit";
    private static final String PILLAR_3A =
            "Beiträge an anerkannte Formen der geb. Selbstvorsorge (3. Säule a)";
    private static final String INCOME_TOTAL = "Total der Einkünfte";
    private static final String DEDUCTIONS_TOTAL = "Total der Abzüge";
    private static final String GIFTS =
            "Schenkungen, Erbvorbezug, Erbschaften, Beteiligung an Erbengemeinschaften, ";

    static final List<FormSection> SECTIONS =
            List.of(
                    persons(),
                    income(),
                    SubForms2026.jobCosts(),
                    SubForms2026.premiums(),
                    SubForms2026.education(),
                    SubForms2026.securities(),
                    SubForms2026.debts(),
                    SubForms2026.health(),
                    deductions(),
                    incomeTotal(),
                    assets());

    private Form2026() {}

    /** Page 1 has no codes. */
    private static FormSection persons() {
        String pensionFund = "Ordentliche Beiträge an die Pensionskasse (2. Säule)?";
        return new SectionBuilder("persons", "Personalien")
                .one("", "pension_fund_p1", pensionFund + P1)
                .one("", "pension_fund_p2", pensionFund + P2)
                .one("", "children", "Kinder in Ihrem Haushalt")
                .one("", "supported", "Erwerbsunfähige oder beschränkt erwerbsfähige Personen")
                .build();
    }

    private static FormSection income() {
        return new SectionBuilder("income", "Einkünfte im In- und Ausland")
                .one("1.1", "100", "Haupterwerb" + P1)
                .one("1.1", "101", "Haupterwerb" + P2)
                .one("1.2", "102", "Nebenerwerb" + P1)
                .one("1.2", "103", "Nebenerwerb" + P2)
                .openOne("2.1", "120", SELF_EMPLOYED + "Haupterwerb" + P1)
                .openOne("2.1", "121", SELF_EMPLOYED + "Haupterwerb" + P2)
                .openOne("2.2", "122", SELF_EMPLOYED + "Nebenerwerb" + P1)
                .openOne("2.2", "123", SELF_EMPLOYED + "Nebenerwerb" + P2)
                .openOne("3.1", "130", "AHV- / IV-Renten (100%)" + P1)
                .openOne("3.1", "131", "AHV- / IV-Renten (100%)" + P2)
                .openOne("3.2", "134", "Renten / Pensionen" + P1)
                .openOne("3.2", "135", "Renten / Pensionen" + P1)
                .openOne("3.2", "136", "Renten / Pensionen" + P2)
                .openOne("3.2", "137", "Renten / Pensionen" + P2)
                .one("3.3", "140", UNEMPLOYED + P1)
                .one("3.3", "141", UNEMPLOYED + P2)
                .one("3.4", "142", ALLOWANCES + P1)
                .one("3.4", "143", ALLOWANCES + P2)
                .one("4.1", "150", "Ertrag aus Wertschriften, Guthaben und Lotterien")
                .openOne("4.2", "151", "Davon aus qualifizierten Beteiligungen")
                .openOne(
                        "5.1",
                        "160",
                        "Unterhaltsbeiträge vom geschiedenen / getrennten Ehegatten / Partn.")
                .openOne("5.2", "161", "Unterhaltsbeiträge für minderjährige Kinder")
                .openOne("5.3", "162", "Ertrag aus Geschäfts- und Korporationsanteilen")
                .openOne("5.4", "163", "Weitere Einkünfte")
                .openOne("5.5", "164", "Kapitalabfindungen für wiederkehrende Leistungen")
                .openOne("6", "188", "Nettoertrag aus Liegenschaften")
                .totalOne("7", "199", INCOME_TOTAL)
                .build();
    }

    private static FormSection deductions() {
        return new SectionBuilder("deductions", "Abzüge")
                .two("11.1", "220", JOB_COSTS + P1)
                .two("11.2", "240", JOB_COSTS + P2)
                .two("12", "250", "Schuldzinsen")
                .openTwo(
                        "13.1",
                        "254",
                        "Unterhaltsbeiträge an den geschiedenen oder getrennt lebenden"
                                + " Ehegatten / Partn.")
                .openTwo("13.2", "255", "Unterhaltsbeiträge für minderjährige Kinder")
                .openTwo("13.3", "256", "Rentenleistungen, abzugsfähig: Ertragsanteil")
                .one("14.1", "262", PILLAR_3A + ", eff." + P1)
                .two("14.1", "260", PILLAR_3A + P1)
                .one("14.2", "263", PILLAR_3A + ", eff." + P2)
                .two("14.2", "261", PILLAR_3A + P2)
                .one("14.3", "276", PILLAR_3A + ", Einkauf" + P1)
                .one("14.3", "278", PILLAR_3A + ", Einkauf" + P2)
                .two("14.3", "264", PILLAR_3A + ", Einkauf")
                .two("15", "270", "Versicherungsprämien, Zinsen von Sparkapitalien")
                .two(
                        "16.1",
                        "280",
                        "Beiträge an die AHV, IV und 2. Säule, sofern nicht unter Ziff. 1 und 2"
                                + " abgezogen")
                .two("16.2", "292", "Berufsorientierte Aus- und Weiterbildungskosten")
                .two("16.3", "283", "Kosten für die Verwaltung des beweglichen Privatvermögens")
                .openTwo("16.4", "3160", "Behinderungsbedingte Kosten")
                .two("16.5", "284", "Weitere Abzüge (z.B. Beiträge an politische Parteien)")
                .two("16.6", "376", "Abzug für fremdbetreute Kinder")
                .two("17", "290", "Sonderabzug bei Erwerbstätigkeit beider Ehegatten/Partn.")
                .totalTwo("18", "299", DEDUCTIONS_TOTAL)
                .build();
    }

    private static FormSection incomeTotal() {
        return new SectionBuilder("income_total", "Einkommensberechnung")
                .totalTwo("19", "199", INCOME_TOTAL)
                .totalTwo("20", "299", DEDUCTIONS_TOTAL)
                .totalTwo("21", "310", "Nettoeinkommen")
                .two("22.1", "320", "Krankheits- und Unfallkosten")
                .two("22.2", "324", "Gemeinnützige Zuwendungen")
                .totalTwo("23", "350", "Reineinkommen")
                .two("24.1", "370", "Abzug für Kinder in Ihrem Haushalt")
                .openTwo("24.1", "372", "Abzug für Kinder ausserhalb Ihres Haushaltes")
                .openTwo("24.2", "374", "Abzug für unterstützte Personen")
                .only(Column.FEDERAL, "24.3", "365", "Abzug für Ehegatten / Partn.")
                .totalTwo("25", "390", "Steuerbares Einkommen gesamt")
                .openOnly(
                        Column.STATE, "26.1", "394", "Auf steuerbare Einkünfte in anderen Kantonen")
                .openTwo("26.2", "396", "Auf steuerbare Einkünfte im Ausland")
                .openTwo("27", "398", "Steuerbares Einkommen im Kanton Zürich bzw. in der Schweiz")
                .build();
    }

    private static FormSection assets() {
        return new SectionBuilder("assets", "Vermögen im In- und Ausland")
                .one("30.1", "400", "Wertschriften und Guthaben")
                .one("30.2", "404", "Bargeld, Gold und andere Edelmetalle")
                .one("30.3", "406", "Lebens- und Rentenversicherungen")
                .one("30.4", "412", "Motorfahrzeuge")
                .openOne("30.5", "414", "Geschäfts-/Korporationsanteile")
                .one("30.6", "416", "Übrige Vermögenswerte")
                .openOne("31.1", "421", "Liegenschaften, zum Verkehrswert besteuert")
                .openOne(
                        "31.2",
                        "422",
                        "Liegenschaften, zum Ertragswert besteuert (Land- oder Forstwirtschaft)")
                .openOne(
                        "32",
                        "430",
                        "Eigenkapital Selbständigerwerbender ohne Geschäftswertschriften")
                .totalOne("33", "460", "Total der Vermögenswerte")
                .one("34", "470", "Schulden")
                .totalOne("35", "490", "Steuerbares Vermögen gesamt")
                .openOne("36.1", "494", "Auf steuerbare Vermögenswerte in anderen Kantonen")
                .openOne("36.2", "496", "Auf steuerbare Vermögenswerte im Ausland")
                .openOne("37", "498", "Steuerbares Vermögen im Kanton Zürich")
                .openOne("40", "510", "Kapitalleistungen")
                .openOne("50.1", "516", GIFTS + "erhalten")
                .openOne("50.2", "519", GIFTS + "ausgerichtet")
                .build();
    }
}
