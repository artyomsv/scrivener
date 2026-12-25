package docvault.pack.chzhtax;

import static docvault.pack.chzhtax.Fields.keyAmount;
import static docvault.pack.chzhtax.Fields.other;
import static docvault.pack.chzhtax.Fields.personAmount;
import static docvault.pack.chzhtax.Fields.personKeyAmount;

import docvault.pack.api.FieldDef;
import docvault.pack.api.ValueType;
import java.util.List;

/**
 * The fields of papers for provision, insurance, health, children and other costs (docs/spec/07,
 * 6.2 and 6.4).
 */
final class CostFields {

    static final List<FieldDef> ALL =
            List.of(
                    // pillar3a_certificate
                    personKeyAmount("paid_ordinary", "Total Beiträge an die Säule 3a"),
                    personKeyAmount("paid_purchase", "Total Einkaufsbeiträge in die Säule 3a"),
                    other("purchase_for_year", "Steuerperiode des Einkaufs", ValueType.YEAR),
                    other(
                            "contract_last4",
                            "Vorsorgepolice oder Vorsorgevereinbarung (letzte 4 Zeichen)",
                            ValueType.IDENTIFIER),
                    // pension_fund_purchase
                    personKeyAmount("amount", "Betrag"),
                    // health_premiums
                    personKeyAmount("premiums_health", "Private Krankenversicherungsprämien"),
                    personKeyAmount("premiums_accident", "Private Unfallversicherungsprämien"),
                    personKeyAmount("premium_reduction", "Erhaltene Prämienverbilligungen"),
                    other(
                            "reduction_included",
                            "Prämienverbilligung schon berücksichtigt",
                            ValueType.YES_NO),
                    // health_costs_overview
                    personKeyAmount(
                            "own_share_total",
                            "Selbstbehalt gemäss Abrechnung Krankenkasse und Versicherung"),
                    personKeyAmount("not_covered", "Nicht versicherte Kosten"),
                    // medical_bill
                    other("invoice_number", "Rechnungsnummer", ValueType.IDENTIFIER),
                    other("invoice_date", "Rechnungsdatum", ValueType.DATE),
                    personAmount("amount_total", "Rechnungsbetrag"),
                    personAmount(
                            "amount_reimbursed", "Vergütungen der Krankenkasse oder Versicherung"),
                    other("cost_group", "Art der Aufwendungen", ValueType.TEXT),
                    other(
                            "in_insurer_overview",
                            "In der Zusammenstellung der Krankenkasse enthalten",
                            ValueType.YES_NO),
                    // insurance_premium
                    other("premium_kind", "Art der Versicherung", ValueType.TEXT),
                    // life_insurance_value
                    keyAmount("tax_value", "Steuerwert"),
                    other("start_year", "Abschlussjahr", ValueType.YEAR),
                    other("end_year", "Ablaufsjahr", ValueType.YEAR),
                    // childcare_statement
                    personKeyAmount("costs_total", "Kinderdrittbetreuungskosten"),
                    other("costs_flat", "Kosten nur pauschal ausgewiesen", ValueType.YES_NO),
                    personAmount("meals_part", "Verpflegung"),
                    personAmount("subsidy", "Beiträge Dritter an die Betreuung"),
                    other("provider_kind", "Art der Betreuung", ValueType.TEXT),
                    // family_allowance
                    other("paid_directly", "Direkt ausbezahlt", ValueType.YES_NO),
                    // daily_allowance
                    other("kind", "Art des Taggelds", ValueType.TEXT),
                    // education_cost
                    personAmount("paid_by_others", "Beitrag Arbeitgeber oder weiterer Stellen"),
                    other("course", "Bezeichnung der Aus- oder Weiterbildung", ValueType.TEXT),
                    // donation_receipt
                    other("date", "Datum", ValueType.DATE),
                    other("receiver_kind", "Art des Empfängers", ValueType.TEXT),
                    // transport_pass
                    other("valid_from", "Gültig von", ValueType.DATE),
                    other("valid_to", "Gültig bis", ValueType.DATE));

    private CostFields() {}
}
