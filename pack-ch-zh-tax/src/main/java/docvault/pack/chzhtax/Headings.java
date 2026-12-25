package docvault.pack.chzhtax;

import java.util.List;
import java.util.Map;

/**
 * Typical headings of each document type, those of docs/spec/07, section 7.1. The table there says
 * which of them stand on an official paper and which are not verified.
 */
final class Headings {

    private static final Map<String, List<String>> ALL =
            Map.ofEntries(
                    entry("salary_certificate", "Lohnausweis", "Bruttolohn total", "Nettolohn"),
                    entry(
                            "pillar3a_certificate",
                            "Bescheinigung über Vorsorgebeiträge",
                            "Total Beiträge an die Säule 3a",
                            "Total Einkaufsbeiträge in die Säule 3a"),
                    entry(
                            "pension_fund_purchase",
                            "Bescheinigung über Vorsorgebeiträge",
                            "Beiträge an Einrichtungen der beruflichen Vorsorge (2. Säule)",
                            "Freiwillige Einkaufsbeiträge"),
                    entry(
                            "bank_tax_statement",
                            "Steuerauszug",
                            "eSteuerauszug",
                            "Steuerverzeichnis"),
                    entry(
                            "bank_interest_statement",
                            "Zinsausweis",
                            "Kapitalausweis",
                            "Kontoabschluss"),
                    entry(
                            "debt_statement",
                            "Schuld am 31. Dezember",
                            "Schuldzinsen",
                            "Schuld- und Zinsausweis"),
                    entry(
                            "health_premiums",
                            "Prämienbescheinigung",
                            "Prämienzusammenstellung",
                            "Prämienverbilligung"),
                    entry(
                            "health_costs_overview",
                            "Kostenzusammenstellung",
                            "Selbstbehalt",
                            "Nicht versicherte Kosten"),
                    entry("medical_bill", "Rechnung", "Honorarrechnung", "Rückforderungsbeleg"),
                    entry(
                            "insurance_premium",
                            "Unfallversicherungsprämien",
                            "Lebens- und Rentenversicherungsprämien",
                            "Prämienrechnung"),
                    entry("life_insurance_value", "Steuerwert", "Rückkaufswert", "Abschlussjahr"),
                    entry(
                            "childcare_statement",
                            "Kinderkrippe",
                            "Kinderhort",
                            "Kinderdrittbetreuungskosten",
                            "Betreuungskosten"),
                    entry(
                            "family_allowance",
                            "Familienzulagen",
                            "Ausgleichskasse",
                            "Kinderzulagen"),
                    entry(
                            "daily_allowance",
                            "Arbeitslosenkasse",
                            "Taggelder",
                            "EO-Entschädigung",
                            "Mutterschaftsentschädigung"),
                    entry(
                            "education_cost",
                            "Aus- und Weiterbildungskosten",
                            "Kursrechnung",
                            "Kursgebühr"),
                    entry(
                            "donation_receipt",
                            "Spendenbescheinigung",
                            "Zuwendung",
                            "Spendenbestätigung"),
                    entry("transport_pass", "Abonnement", "Generalabonnement"),
                    entry(
                            "filed_return",
                            "Steuererklärung",
                            "Wertschriften- und Guthabenverzeichnis",
                            "Schuldenverzeichnis",
                            "Berufsauslagen"),
                    entry("filing_receipt", "Eingangsbestätigung", "Quittung"),
                    entry("tax_decision", "Einschätzungsentscheid", "Veranlagungsverfügung"),
                    entry("tax_bill", "Provisorische Rechnung", "Schlussrechnung"),
                    entry(
                            "unsupported_tax_paper",
                            "Rentenbescheinigung",
                            "Kapitalleistungen",
                            "Erbschaften",
                            "Unterhaltsbeiträge"));

    private Headings() {}

    /** Empty for the type of all other papers. */
    static List<String> of(String typeId) {
        return ALL.getOrDefault(typeId, List.of());
    }

    private static Map.Entry<String, List<String>> entry(String shortId, String... headings) {
        return Map.entry(Names.id(shortId), List.of(headings));
    }
}
