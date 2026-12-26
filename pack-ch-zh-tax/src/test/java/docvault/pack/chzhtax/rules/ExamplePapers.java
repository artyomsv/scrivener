package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueType;
import java.util.UUID;

/** The papers of the couple in the examples of the canton. The pack has rules only for 2026. */
final class ExamplePapers {

    private ExamplePapers() {}

    /** A couple with a pension fund that has nothing else to declare. */
    static AssetYear couple() {
        return AssetYear.couple()
                .says("complete_income", "YES")
                .says("complete_deductions", "YES")
                .says("pension_fund_p1", "YES")
                .says("pension_fund_p2", "YES");
    }

    /** With a cross in box G, and for the whole year. */
    static DocumentFact salary(String name, UUID person, String net) {
        return new TestPaper(name, "salary_certificate", person)
                .word("period_from", ValueType.DATE, "2026-01-01")
                .word("period_to", ValueType.DATE, "2026-12-31")
                .word("side_job", ValueType.YES_NO, "false")
                .word("free_transport", ValueType.YES_NO, "false")
                .word("canteen", ValueType.YES_NO, "true")
                .francs("net_salary", net)
                .build();
    }

    static DocumentFact donation(String kind, String amount) {
        return new TestPaper(kind, "donation_receipt", TestYear.PRIMARY)
                .word("receiver_kind", ValueType.TEXT, kind)
                .francs("amount", amount)
                .build();
    }

    static AssetYear assets(String securities) {
        return couple().amount("line_400", securities)
                .paper("life_insurance_value", "tax_value=5470")
                .amount("vehicle_value", "20000")
                .amount("line_421", "1050000")
                .paper("debt_statement", "debt=750000", "interest=0.00");
    }

    /**
     * The list of securities.
     *
     * @param rows tax value, income A, income B and claim, with a space between them. The canton
     *     prints no claim for a row, so it is 35% of the income A
     */
    static AssetYear securities(String... rows) {
        AssetYear year = couple();
        for (String row : rows) {
            String[] cells = row.split(" ", -1);
            year.paper(
                    "bank_tax_statement",
                    "tax_value_total=" + cells[0],
                    "income_a=" + cells[1],
                    "income_b=" + cells[2],
                    "withholding_claim=" + cells[3]);
        }
        return year;
    }

    static void assertAmount(AssetYear year, String line, String amount) {
        assertEquals(amount, year.amountOf(line), line);
    }
}
