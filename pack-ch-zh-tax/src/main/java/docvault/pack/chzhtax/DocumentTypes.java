package docvault.pack.chzhtax;

import docvault.pack.api.DocumentTypeDef;
import java.util.List;

/**
 * The document types of docs/spec/07, section 5. Each has its fields and then those that find a
 * paper that is there twice.
 */
final class DocumentTypes {

    static final List<DocumentTypeDef> ALL =
            List.of(
                    type(
                            "salary_certificate",
                            "Lohnausweis (Formular 11)",
                            List.of(
                                    "period_from",
                                    "period_to",
                                    "free_transport",
                                    "canteen",
                                    "salary",
                                    "fringe_benefits",
                                    "irregular_benefits",
                                    "capital_benefits",
                                    "participation_rights",
                                    "board_fees",
                                    "other_benefits",
                                    "gross_salary",
                                    "social_contributions",
                                    "pension_fund_ordinary",
                                    "pension_fund_purchase",
                                    "net_salary",
                                    "source_tax",
                                    "expenses_flat",
                                    "remarks",
                                    "side_job"),
                            List.of("period_from", "period_to", "net_salary")),
                    type(
                            "pillar3a_certificate",
                            "Bescheinigung über Vorsorgebeiträge, Säule 3a",
                            List.of(
                                    "paid_ordinary",
                                    "paid_purchase",
                                    "purchase_for_year",
                                    "contract_last4"),
                            List.of("contract_last4", "paid_ordinary")),
                    type(
                            "pension_fund_purchase",
                            "Bescheinigung über Vorsorgebeiträge, 2. Säule",
                            List.of("amount"),
                            List.of("amount")),
                    type(
                            "bank_tax_statement",
                            "Steuerauszug, eSteuerauszug",
                            List.of(
                                    "e_statement",
                                    "statement_id",
                                    "client_last4",
                                    "tax_value_total",
                                    "income_a",
                                    "income_b",
                                    "withholding_claim",
                                    "debt_total",
                                    "debt_interest",
                                    "expense_item",
                                    "securities_value",
                                    "foreign_tax_credit",
                                    "savings_interest"),
                            List.of("client_last4", "tax_value_total")),
                    type(
                            "bank_interest_statement",
                            "Zins- und Kapitalausweis",
                            List.of(
                                    "account_last4",
                                    "tax_value",
                                    "interest_gross",
                                    "withholding_tax",
                                    "account_fees"),
                            List.of("account_last4", "tax_value")),
                    type(
                            "debt_statement",
                            "Schuld- und Zinsausweis",
                            List.of("debt", "interest", "creditor"),
                            List.of("debt", "interest")),
                    type(
                            "health_premiums",
                            "Prämienbescheinigung der Krankenkasse",
                            List.of(
                                    "premiums_health",
                                    "premiums_accident",
                                    "premium_reduction",
                                    "reduction_included"),
                            List.of("premiums_health")),
                    type(
                            "health_costs_overview",
                            "Kostenzusammenstellung der Krankenkasse",
                            List.of("own_share_total", "not_covered"),
                            List.of("own_share_total")),
                    type(
                            "medical_bill",
                            "Rechnung Arzt, Zahnarzt, Apotheke, Optiker",
                            List.of(
                                    "invoice_number",
                                    "invoice_date",
                                    "amount_total",
                                    "amount_reimbursed",
                                    "cost_group",
                                    "in_insurer_overview"),
                            List.of("invoice_number", "amount_total")),
                    type(
                            "insurance_premium",
                            "Prämienrechnung Lebens- oder Unfallversicherung",
                            List.of("amount", "premium_kind", "invoice_number"),
                            List.of("invoice_number", "amount")),
                    type(
                            "life_insurance_value",
                            "Bescheinigung Steuerwert Lebensversicherung",
                            List.of("tax_value", "start_year", "end_year"),
                            List.of("tax_value")),
                    type(
                            "childcare_statement",
                            "Bestätigung Betreuungskosten",
                            List.of(
                                    "costs_total",
                                    "costs_flat",
                                    "meals_part",
                                    "subsidy",
                                    "provider_kind"),
                            List.of("costs_total")),
                    type(
                            "family_allowance",
                            "Bescheinigung Familienzulagen (direkt ausbezahlt)",
                            List.of("amount", "paid_directly"),
                            List.of("amount")),
                    type(
                            "daily_allowance",
                            "Bescheinigung Taggelder (ALV, EO, Kranken- und Unfallversicherung)",
                            List.of("amount", "kind", "paid_directly"),
                            List.of("kind", "amount")),
                    type(
                            "education_cost",
                            "Rechnung Aus- und Weiterbildung",
                            List.of("amount", "paid_by_others", "course", "invoice_number"),
                            List.of("invoice_number", "amount")),
                    type(
                            "donation_receipt",
                            "Spendenbescheinigung",
                            List.of("amount", "date", "receiver_kind"),
                            List.of("amount", "date")),
                    type(
                            "transport_pass",
                            "Rechnung oder Quittung Abonnement",
                            List.of("amount", "valid_from", "valid_to", "invoice_number"),
                            List.of("invoice_number", "amount")),
                    type(
                            "filed_return",
                            "Eingereichte Steuererklärung",
                            List.of(
                                    "total_income",
                                    "total_deductions_state",
                                    "net_income_state",
                                    "taxable_income_state",
                                    "taxable_income_federal",
                                    "taxable_assets",
                                    "debts"),
                            List.of("total_income")),
                    type(
                            "filing_receipt",
                            "Eingangsbestätigung",
                            List.of("submitted_on", "receipt_number"),
                            List.of("submitted_on")),
                    type(
                            "tax_decision",
                            "Einschätzungsentscheid, Veranlagungsverfügung",
                            List.of(
                                    "tax_kind",
                                    "decision_date",
                                    "taxable_income",
                                    "rate_income",
                                    "taxable_assets",
                                    "rate_assets",
                                    "changes"),
                            List.of("tax_kind", "decision_date")),
                    type(
                            "tax_bill",
                            "Provisorische Rechnung, Schlussrechnung",
                            List.of(
                                    "bill_kind",
                                    "tax_kind",
                                    "invoice_number",
                                    "amount",
                                    "already_paid",
                                    "withholding_credit",
                                    "bill_interest",
                                    "due_date"),
                            List.of("invoice_number")),
                    type(
                            "unsupported_tax_paper",
                            "Rente, Liegenschaft, Unterhalt, Selbständigkeit, Erbschaft",
                            List.of("topic"),
                            List.of()),
                    type("other", "Andere", List.of(), List.of()));

    private DocumentTypes() {}

    private static DocumentTypeDef type(
            String shortId,
            String originalName,
            List<String> fields,
            List<String> duplicateFields) {
        return new DocumentTypeDef(
                Names.id(shortId),
                Names.key("type", shortId),
                originalName,
                fields.stream().map(Names::id).toList(),
                duplicateFields.stream().map(Names::id).toList());
    }
}
