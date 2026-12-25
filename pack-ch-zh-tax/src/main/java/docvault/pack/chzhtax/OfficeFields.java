package docvault.pack.chzhtax;

import static docvault.pack.chzhtax.Fields.amount;
import static docvault.pack.chzhtax.Fields.keyAmount;
import static docvault.pack.chzhtax.Fields.other;

import docvault.pack.api.FieldDef;
import docvault.pack.api.ValueType;
import java.util.List;

/** The fields of papers from and to the tax office (docs/spec/07, section 6.4). */
final class OfficeFields {

    static final List<FieldDef> ALL =
            List.of(
                    // filed_return
                    keyAmount("total_income", "Total der Einkünfte"),
                    keyAmount("total_deductions_state", "Total der Abzüge, Staatssteuer"),
                    keyAmount("net_income_state", "Nettoeinkommen, Staatssteuer"),
                    keyAmount("taxable_income_state", "Steuerbares Einkommen gesamt, Staatssteuer"),
                    keyAmount(
                            "taxable_income_federal", "Steuerbares Einkommen gesamt, Bundessteuer"),
                    keyAmount("taxable_assets", "Steuerbares Vermögen"),
                    amount("debts", "Schulden"),
                    // filing_receipt
                    other("submitted_on", "Eingereicht am", ValueType.DATE),
                    other("receipt_number", "Nummer der Bestätigung", ValueType.IDENTIFIER),
                    // tax_decision
                    other("tax_kind", "Steuerart", ValueType.TEXT),
                    other("decision_date", "Datum des Entscheids", ValueType.DATE),
                    keyAmount("taxable_income", "Steuerbares Einkommen"),
                    amount("rate_income", "Satzbestimmendes Einkommen"),
                    amount("rate_assets", "Satzbestimmendes Vermögen"),
                    other("changes", "Abweichungen von der Steuererklärung", ValueType.TEXT),
                    // tax_bill
                    other("bill_kind", "Art der Rechnung", ValueType.TEXT),
                    amount("already_paid", "Geleistete Zahlungen"),
                    amount("withholding_credit", "Verrechnungssteuerguthaben"),
                    amount("bill_interest", "Zinsen der Steuerrechnung"),
                    other("due_date", "Zahlbar bis", ValueType.DATE),
                    // unsupported_tax_paper
                    other("topic", "Thema", ValueType.TEXT));

    private OfficeFields() {}
}
