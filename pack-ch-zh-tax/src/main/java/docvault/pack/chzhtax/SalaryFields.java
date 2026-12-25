package docvault.pack.chzhtax;

import static docvault.pack.chzhtax.Fields.amount;
import static docvault.pack.chzhtax.Fields.other;
import static docvault.pack.chzhtax.Fields.personAmount;
import static docvault.pack.chzhtax.Fields.personKeyAmount;

import docvault.pack.api.FieldDef;
import docvault.pack.api.ValueType;
import java.util.List;

/** The fields of the salary certificate (docs/spec/07, section 6.1). */
final class SalaryFields {

    static final List<FieldDef> ALL =
            List.of(
                    // salary_certificate
                    other("period_from", "E Lohnperiode von", ValueType.DATE),
                    other("period_to", "E Lohnperiode bis", ValueType.DATE),
                    other(
                            "free_transport",
                            "F Unentgeltliche Beförderung zwischen Wohn- und Arbeitsort",
                            ValueType.YES_NO),
                    other("canteen", "G Kantinenverpflegung/Lunch-Checks", ValueType.YES_NO),
                    amount("salary", "1 Lohn"),
                    amount("fringe_benefits", "2 Gehaltsnebenleistungen"),
                    amount("irregular_benefits", "3 Unregelmässige Leistungen"),
                    amount("capital_benefits", "4 Kapitalleistungen"),
                    amount("participation_rights", "5 Beteiligungsrechte gemäss Beiblatt"),
                    amount("board_fees", "6 Verwaltungsratsentschädigungen"),
                    amount("other_benefits", "7 Andere Leistungen"),
                    personKeyAmount("gross_salary", "8 Bruttolohn total"),
                    personAmount("social_contributions", "9 Beiträge AHV/IV/EO/ALV/NBUV"),
                    personKeyAmount(
                            "pension_fund_ordinary",
                            "10.1 Berufliche Vorsorge: Ordentliche Beiträge"),
                    personKeyAmount(
                            "pension_fund_purchase",
                            "10.2 Berufliche Vorsorge: Beiträge für den Einkauf"),
                    personKeyAmount("net_salary", "11 Nettolohn"),
                    personAmount("source_tax", "12 Quellensteuerabzug"),
                    amount("expenses_flat", "13.2 Pauschalspesen"),
                    other("remarks", "15 Bemerkungen", ValueType.TEXT),
                    other("side_job", "Nebenerwerb", ValueType.YES_NO));

    private SalaryFields() {}
}
