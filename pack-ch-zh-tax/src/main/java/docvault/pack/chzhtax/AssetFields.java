package docvault.pack.chzhtax;

import static docvault.pack.chzhtax.Fields.amount;
import static docvault.pack.chzhtax.Fields.keyAmount;
import static docvault.pack.chzhtax.Fields.other;

import docvault.pack.api.FieldDef;
import docvault.pack.api.ValueType;
import java.util.List;

/** The fields of papers of a bank or a creditor (docs/spec/07, section 6.3). */
final class AssetFields {

    static final List<FieldDef> ALL =
            List.of(
                    // bank_tax_statement
                    other("e_statement", "eSteuerauszug", ValueType.YES_NO),
                    other("statement_id", "ID des Steuerauszugs", ValueType.IDENTIFIER),
                    other("client_last4", "Kundennummer (letzte 4 Zeichen)", ValueType.IDENTIFIER),
                    keyAmount("tax_value_total", "Total Steuerwert"),
                    keyAmount("income_a", "Bruttoertrag A: Werte mit Verrechnungssteuerabzug"),
                    keyAmount("income_b", "Bruttoertrag B: Werte ohne Verrechnungssteuerabzug"),
                    keyAmount("withholding_claim", "Verrechnungssteueranspruch"),
                    keyAmount("debt_total", "Total Schulden"),
                    keyAmount("debt_interest", "Total Schuldzinsen"),
                    keyAmount("expense_item", "Abzugsberechtigte Vermögensverwaltungskosten"),
                    keyAmount("securities_value", "Steuerwert der Wertschriften"),
                    amount("foreign_tax_credit", "Anrechnung ausländischer Quellensteuern"),
                    keyAmount("savings_interest", "Zinsen von Sparkapitalien"),
                    // bank_interest_statement
                    other("account_last4", "IBAN (letzte 4 Zeichen)", ValueType.IDENTIFIER),
                    keyAmount("interest_gross", "Bruttozins"),
                    keyAmount("withholding_tax", "Verrechnungssteuer"),
                    amount("account_fees", "Kontoführungsgebühren"),
                    // debt_statement
                    keyAmount("debt", "Schuld am 31. Dezember"),
                    keyAmount("interest", "Schuldzinsen"),
                    other("creditor", "Gläubiger", ValueType.TEXT));

    private AssetFields() {}
}
