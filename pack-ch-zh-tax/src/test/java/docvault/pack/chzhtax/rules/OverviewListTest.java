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
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-PAC-02: the accounts, debts and insurances of a year (docs/spec/07, section 9.1). */
@Covers("FR-87")
class OverviewListTest {

    private static final String BANK = "TEST bank";

    /** Each of the two gets a paper of it. */
    @Test
    void oneAccountOnThePapersOfTwoPersonsIsOpen() {
        DocumentFact first = account("1", PRIMARY, "TEST-1");
        Overview joint = overview(first, account("2", PARTNER, "TEST-1"));
        assertEquals(Map.of(), totals(joint));
        // Two papers in each of the sections income_assets, assets and withholding_claim
        assertEquals(6, joint.uncheckedValues());

        Overview own = overview(first, account("2", PARTNER, "TEST-2"));
        assertEquals(new BigDecimal("0.02"), totals(own).get("assets"));
        assertEquals(new BigDecimal("0.02"), totals(own).get("income_assets"));
        assertEquals(new BigDecimal("0.02"), totals(own).get("withholding_claim"));
        assertEquals(0, own.uncheckedValues());
    }

    @Test
    void oneLoanOnThePapersOfTwoPersonsIsOpen() {
        Overview found = overview(loan("1", PRIMARY), loan("2", PARTNER));

        assertEquals(Map.of(), totals(found));
        assertEquals(4, found.uncheckedValues());
    }

    @Test
    void twoCopiesOfAJointTaxStatementAreOpen() {
        Overview joint =
                overview(statement("1", PRIMARY, "TEST-1"), statement("2", PARTNER, "TEST-1"));
        assertEquals(Map.of(), totals(joint));
        assertEquals(4, joint.uncheckedValues());

        Overview own =
                overview(statement("1", PRIMARY, "TEST-1"), statement("2", PARTNER, "TEST-2"));
        assertEquals(new BigDecimal("0.02"), totals(own).get("assets"));
        assertEquals(0, own.uncheckedValues());
    }

    /** A total is on a statement once, also if the second one names another person. */
    @Test
    void twoTotalsOnOneTaxStatementAreOpen() {
        DocumentFact paper =
                new TestPaper("1", "bank_tax_statement", PRIMARY)
                        .francs("tax_value_total", "0.01")
                        .francs("tax_value_total", "0.01", PARTNER)
                        .francs("income_a", "0.00")
                        .francs("income_b", "0.00")
                        .build();

        assertEquals(List.of("income_assets"), List.copyOf(totals(overview(paper)).keySet()));
        assertEquals(1, overview(paper).uncheckedValues());
    }

    /** The account without a number can be each account of the bank. */
    @Test
    void aPaperWithAnAccountWithoutItsNumberIsOpenBesideAnother() {
        DocumentFact other = account("2", PRIMARY, "TEST-2");
        TestPaper withRows = new TestPaper("1", "bank_interest_statement", PRIMARY).issuer(BANK);
        number(withRows.row(1), "TEST-1")
                .francs("tax_value", "0.01")
                .francs("interest_gross", "0.00");
        withRows.row(2).francs("tax_value", "0.02").francs("interest_gross", "0.00");
        TestPaper withoutRows = new TestPaper("1", "bank_interest_statement", PRIMARY).issuer(BANK);
        number(withoutRows, "TEST-1")
                .francs("tax_value", "0.01")
                .francs("tax_value", "0.02")
                .francs("interest_gross", "0.00")
                .francs("interest_gross", "0.00");

        for (TestPaper paper : List.of(withRows, withoutRows)) {
            assertEquals(new BigDecimal("0.03"), totals(overview(paper.build())).get("assets"));
            Overview open = overview(paper.build(), other);
            assertEquals(null, totals(open).get("assets"));
            assertEquals(2, open.uncheckedValues());

            Overview read = overview(number(paper, "TEST-3").build(), other);
            assertEquals(new BigDecimal("0.04"), totals(read).get("assets"));
            assertEquals(0, read.uncheckedValues());
        }
    }

    /** Else the sum would be too low in silence. */
    @Test
    void anAccountWithoutItsAmountIsCounted() {
        TestPaper paper = new TestPaper("1", "bank_interest_statement", PRIMARY);
        paper.row(1).francs("tax_value", "0.01").francs("interest_gross", "0.00");
        paper.row(2).francs("interest_gross", "0.00");
        assertOneMissing("assets", "0.01", paper);
        assertEquals(0, overview(paper.francs("tax_value", "0.00").build()).uncheckedValues());

        // The tax of 35% is missing beside the interest of this row.
        paper.row(3).francs("tax_value", "0.00").francs("interest_gross", "0.01");
        assertEquals(1, overview(paper.build()).uncheckedValues());
        assertEquals(
                0, overview(paper.francs("withholding_tax", "0.00").build()).uncheckedValues());
    }

    @Test
    void anAccountWithOnlyItsNumberIsCounted() {
        TestPaper withRows = new TestPaper("1", "bank_interest_statement", PRIMARY);
        number(withRows.row(1), "TEST-1")
                .francs("tax_value", "0.01")
                .francs("interest_gross", "0.00");
        TestPaper withoutRows = new TestPaper("1", "bank_interest_statement", PRIMARY);
        number(withoutRows, "TEST-1").francs("tax_value", "0.01").francs("interest_gross", "0.00");
        withRows.row(2);

        for (TestPaper paper : List.of(withRows, withoutRows)) {
            assertEquals(0, overview(paper.build()).uncheckedValues());
            // Its balance and its interest
            Overview found = overview(number(paper, "TEST-2").build());
            assertEquals(new BigDecimal("0.01"), totals(found).get("assets"));
            assertEquals(2, found.uncheckedValues());
        }
    }

    @Test
    void aDebtOrAnInsuranceWithoutItsAmountIsCounted() {
        TestPaper loans = new TestPaper("1", "debt_statement", PRIMARY);
        loans.row(1).francs("debt", "0.01").francs("interest", "0.01");
        loans.row(2).francs("debt", "0.02");
        assertOneMissing("debts", "0.03", loans);
        loans.francs("interest", "0.00");
        loans.row(3).francs("interest", "0.00");
        assertOneMissing("debts", "0.03", loans);

        TestPaper policies = new TestPaper("1", "life_insurance_value", PRIMARY);
        policies.row(1).francs("tax_value", "0.01");
        policies.row(2).word("start_year", ValueType.YEAR, "1970");
        assertOneMissing("assets", "0.01", policies);
    }

    @Test
    void twoAccountsOnOnePaperCountBoth() {
        DocumentFact paper =
                new TestPaper("1", "bank_interest_statement", PRIMARY)
                        .francs("tax_value", "0.01")
                        .francs("tax_value", "0.02")
                        .francs("interest_gross", "0.00")
                        .francs("interest_gross", "0.00")
                        .build();

        assertEquals(new BigDecimal("0.03"), totals(overview(paper)).get("assets"));
        assertEquals(0, overview(paper).uncheckedValues());
    }

    /** A total beside its parts has no number of its own. */
    @Test
    void aTotalBesideItsPartsIsOpen() {
        TestPaper loans = new TestPaper("1", "debt_statement", PRIMARY);
        loans.row(1).francs("debt", "0.01").francs("interest", "0.00");
        loans.row(2).francs("debt", "0.02").francs("interest", "0.00");
        assertEquals(new BigDecimal("0.03"), totals(overview(loans.build())).get("debts"));
        loans.row(3).francs("debt", "0.03").francs("interest", "0.00");
        assertEquals(null, totals(overview(loans.build())).get("debts"));
        assertEquals(1, overview(loans.build()).uncheckedValues());
    }

    /** With two checked numbers, two equal amounts are two accounts. */
    @Test
    void twoEqualAmountsOnOnePaperCountOnlyWithTwoNumbers() {
        DocumentFact two = twoAccounts("TEST-1", "TEST-2");
        assertEquals(new BigDecimal("0.02"), totals(overview(two)).get("assets"));
        assertEquals(0, overview(two).uncheckedValues());

        for (DocumentFact other :
                List.of(twoAccounts("TEST-1", "TEST-1"), unchecked(two, "account_last4"))) {
            assertEquals(null, totals(overview(other)).get("assets"));
            assertEquals(1, overview(other).uncheckedValues());
        }
    }

    /** One number in two rows is one account, also if the amounts are different. */
    @Test
    void oneAccountInTwoRowsIsOpen() {
        TestPaper paper = new TestPaper("1", "bank_interest_statement", PRIMARY);
        number(paper.row(1), "TEST-1").francs("tax_value", "0.01").francs("interest_gross", "0.00");
        number(paper.row(2), "TEST-1").francs("tax_value", "0.02").francs("interest_gross", "0.00");

        assertEquals(null, totals(overview(paper.build())).get("assets"));
        assertEquals(1, overview(paper.build()).uncheckedValues());
    }

    private static void assertOneMissing(String section, String sum, TestPaper paper) {
        Overview found = overview(paper.build());
        assertEquals(new BigDecimal(sum), totals(found).get(section));
        assertEquals(1, found.uncheckedValues());
    }

    private static DocumentFact twoAccounts(String first, String second) {
        TestPaper paper = new TestPaper("1", "bank_interest_statement", PRIMARY);
        number(paper.row(1), first).francs("tax_value", "0.01").francs("interest_gross", "0.00");
        number(paper.row(2), second).francs("tax_value", "0.01").francs("interest_gross", "0.00");
        return paper.build();
    }

    private static TestPaper number(TestPaper paper, String number) {
        return paper.word("account_last4", ValueType.IDENTIFIER, number);
    }

    private static DocumentFact account(String name, UUID person, String number) {
        return number(new TestPaper(name, "bank_interest_statement", person).issuer(BANK), number)
                .francs("tax_value", "0.01")
                .francs("interest_gross", "0.01")
                .francs("withholding_tax", "0.01")
                .build();
    }

    private static DocumentFact loan(String name, UUID person) {
        return new TestPaper(name, "debt_statement", person)
                .issuer(BANK)
                .francs("debt", "0.01")
                .francs("interest", "0.01")
                .build();
    }

    private static DocumentFact statement(String name, UUID person, String number) {
        return new TestPaper(name, "bank_tax_statement", person)
                .issuer(BANK)
                .francs("tax_value_total", "0.01")
                .francs("income_a", "0.00")
                .francs("income_b", "0.01")
                .word("client_last4", ValueType.IDENTIFIER, number)
                .build();
    }
}
