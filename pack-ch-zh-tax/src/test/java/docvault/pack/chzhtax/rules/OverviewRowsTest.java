package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.OverviewPapers.overview;
import static docvault.pack.chzhtax.rules.OverviewPapers.totals;
import static docvault.pack.chzhtax.rules.OverviewPapers.unchecked;
import static docvault.pack.chzhtax.rules.TestYear.PARTNER;
import static docvault.pack.chzhtax.rules.TestYear.PRIMARY;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.Overview;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** T-PAC-02: each row of a list counts, whatever was read of it (docs/spec/07, section 9.1). */
@Covers("FR-87")
class OverviewRowsTest {

    @Test
    void aDebtWithOnlyItsCreditorIsCounted() {
        TestPaper paper = new TestPaper("1", "debt_statement", PRIMARY);
        creditor(paper.row(1), "TEST-1").francs("debt", "0.01").francs("interest", "0.00");
        assertDebts(0, paper);
        // Its debt and its interest
        creditor(paper.row(2), "TEST-2");
        assertDebts(2, paper);
    }

    @Test
    void anInsuranceWithOnlyItsEndIsCounted() {
        TestPaper paper = new TestPaper("1", "life_insurance_value", PRIMARY);
        paper.row(1).francs("tax_value", "0.01");
        paper.row(2).word("end_year", ValueType.YEAR, "1970");

        Overview found = overview(paper.build());
        assertEquals(Map.of("assets", new BigDecimal("0.01")), totals(found));
        assertEquals(1, found.uncheckedValues());
    }

    @Test
    void anAccountWithOnlyItsFeesIsCounted() {
        TestPaper paper = new TestPaper("1", "bank_interest_statement", PRIMARY);
        paper.row(1)
                .francs("tax_value", "0.01")
                .francs("interest_gross", "0.00")
                .francs("account_fees", "0.01")
                .francs("account_fees", "0.01");
        assertEquals(0, overview(paper.build()).uncheckedValues());

        // Its balance and its interest
        Overview found = overview(paper.row(2).francs("account_fees", "0.01").build());
        assertEquals(new BigDecimal("0.01"), totals(found).get("assets"));
        assertEquals(2, found.uncheckedValues());
    }

    /** Without rows, the field with the most values says how many entries there are. */
    @Test
    void anEntryWithoutARowIsCountedToo() {
        TestPaper loans = new TestPaper("1", "debt_statement", PRIMARY);
        creditor(loans, "TEST-1").francs("debt", "0.01").francs("interest", "0.00");
        assertDebts(0, loans);
        assertDebts(0, creditor(loans, "TEST-1"));
        assertDebts(2, creditor(loans, "TEST-2"));

        DocumentFact fees =
                new TestPaper("1", "bank_interest_statement", PRIMARY)
                        .francs("tax_value", "0.01")
                        .francs("interest_gross", "0.00")
                        .francs("account_fees", "0.01")
                        .francs("account_fees", "0.01")
                        .build();
        assertEquals(2, overview(fees).uncheckedValues());
    }

    @Test
    void theDebtOfOnePersonAndTheInterestOfAnotherAreTwoDebts() {
        TestPaper paper =
                new TestPaper("1", "debt_statement", PRIMARY)
                        .francs("debt", "0.01")
                        .francs("interest", "0.00", PARTNER);
        assertDebts(2, paper);
    }

    /** Only if a person checked the two years. */
    @Test
    void twoInsurancesWithTwoEndsCountBoth() {
        DocumentFact first = policy("1", "1970");
        DocumentFact second = policy("2", "1971");
        Overview found = overview(first, second);
        assertEquals(Map.of("assets", new BigDecimal("0.02")), totals(found));
        assertEquals(0, found.uncheckedValues());

        for (DocumentFact other : List.of(policy("2", "1970"), unchecked(second, "end_year"))) {
            assertEquals(Map.of(), totals(overview(first, other)));
            assertEquals(2, overview(first, other).uncheckedValues());
        }
    }

    /** Else one of two equal amounts can be the total. */
    @Test
    void twoEqualInsurancesOnOnePaperCountOnlyWithTwoEnds() {
        for (String end : List.of("1970", "1971")) {
            TestPaper paper = new TestPaper("1", "life_insurance_value", PRIMARY);
            paper.row(1).francs("tax_value", "0.01").word("end_year", ValueType.YEAR, "1970");
            paper.row(2).francs("tax_value", "0.01").word("end_year", ValueType.YEAR, end);
            Overview found = overview(paper.build());

            boolean isOne = end.equals("1970");
            assertEquals(
                    isOne ? Map.of() : Map.of("assets", new BigDecimal("0.02")), totals(found));
            assertEquals(isOne ? 1 : 0, found.uncheckedValues());
        }
    }

    private static void assertDebts(int uncheckedValues, TestPaper paper) {
        Overview found = overview(paper.build());
        assertEquals(
                Map.of("debts", new BigDecimal("0.01"), "debt_interest", new BigDecimal("0.00")),
                totals(found));
        assertEquals(uncheckedValues, found.uncheckedValues());
    }

    private static TestPaper creditor(TestPaper paper, String name) {
        return paper.word("creditor", ValueType.TEXT, name);
    }

    private static DocumentFact policy(String name, String end) {
        return new TestPaper(name, "life_insurance_value", PRIMARY)
                .issuer("TEST insurer")
                .row(1)
                .francs("tax_value", "0.01")
                .word("end_year", ValueType.YEAR, end)
                .build();
    }
}
