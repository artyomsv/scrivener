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

/** T-PAC-02: a list counts only if each row has its own number (docs/spec/07, section 9.1). */
@Covers("FR-87")
class OverviewRowsTest {

    /** Two loans at one bank: the creditor is there twice, and the amounts only once. */
    @Test
    void anEntryWithoutARowIsOpen() {
        for (String second : List.of("TEST-1", "TEST-2")) {
            TestPaper loans = loan(new TestPaper("1", "debt_statement", PRIMARY), "0.01");
            creditor(loans, "TEST-1");
            assertEquals(new BigDecimal("0.01"), totals(overview(loans.build())).get("debts"));
            assertEquals(0, overview(loans.build()).uncheckedValues());
            // Its debt and its interest
            assertOpen(2, creditor(loans, second));
        }
        for (String second : List.of("1970", "1971")) {
            TestPaper policies =
                    new TestPaper("1", "life_insurance_value", PRIMARY)
                            .francs("tax_value", "0.01")
                            .word("start_year", ValueType.YEAR, "1970");
            assertSum("0.01", policies);
            assertOpen(1, policies.word("start_year", ValueType.YEAR, second));
        }
    }

    @Test
    void twoAccountsWithoutRowsAreOpen() {
        TestPaper paper =
                account(account(new TestPaper("1", "bank_interest_statement", PRIMARY), "0.01"));
        assertOpen(2, paper);
        assertOpen(2, number(number(paper, "TEST-1"), "TEST-2"));
    }

    /** Two numbers that nobody checked are two accounts too. */
    @Test
    void twoUncheckedNumbersAreTwoAccounts() {
        TestPaper paper =
                number(
                        number(
                                account(
                                        new TestPaper("1", "bank_interest_statement", PRIMARY),
                                        "0.01"),
                                "TEST-1"),
                        "TEST-2");
        assertOpen(2, unchecked(paper.build(), "account_last4"));
    }

    /** One field twice is enough, also if no sum has it. */
    @Test
    void twoFeesWithoutRowsAreOpen() {
        TestPaper paper =
                account(new TestPaper("1", "bank_interest_statement", PRIMARY), "0.01")
                        .francs("account_fees", "0.01");
        assertSum("0.01", paper);
        assertOpen(2, paper.francs("account_fees", "0.01"));
    }

    @Test
    void twoAccountsCountOnlyWithTwoCheckedNumbers() {
        DocumentFact two = twoAccounts("TEST-1", "TEST-2");
        assertSum("0.02", two);

        assertOpen(2, twoAccounts("TEST-1", "TEST-1"));
        assertOpen(2, unchecked(two, "account_last4"));
    }

    /** The third row can be the total, and it has no number. */
    @Test
    void aTotalBesideItsPartsIsOpen() {
        TestPaper paper = new TestPaper("1", "bank_interest_statement", PRIMARY);
        number(account(paper.row(1), "0.01"), "TEST-1");
        number(account(paper.row(2), "0.02"), "TEST-2");
        assertSum("0.03", paper);
        assertOpen(2, account(paper.row(3), "0.03"));
    }

    /** A row counts, whatever was read of it. */
    @Test
    void aRowWithoutItsAmountsIsOpen() {
        for (String field : List.of("account_last4", "account_fees", "tax_value")) {
            TestPaper paper = new TestPaper("1", "bank_interest_statement", PRIMARY);
            number(account(paper.row(1), "0.01"), "TEST-1").row(2);
            assertOpen(
                    2,
                    field.equals("account_last4")
                            ? number(paper, "TEST-2")
                            : paper.francs(field, "0.01"));
        }
        TestPaper policies = new TestPaper("1", "life_insurance_value", PRIMARY);
        policies.row(1).francs("tax_value", "0.01").word("end_year", ValueType.YEAR, "1970");
        assertSum("0.01", policies);
        assertOpen(1, policies.row(2).word("end_year", ValueType.YEAR, "1971"));
    }

    /** The tax of 35% is missing beside the interest of this row. */
    @Test
    void anInterestWithoutItsTaxIsOpen() {
        TestPaper paper = new TestPaper("1", "bank_interest_statement", PRIMARY);
        paper.row(1).francs("tax_value", "0.01").francs("interest_gross", "0.01");
        assertOpen(3, paper);
        assertEquals(
                0, overview(paper.francs("withholding_tax", "0.00").build()).uncheckedValues());
    }

    /** An amount that a person adds has no row (docs/spec/05, section 9.6). */
    @Test
    void anAmountAddedByHandBelongsToNoRow() {
        TestPaper paper = new TestPaper("1", "life_insurance_value", PRIMARY);
        paper.row(1).word("end_year", ValueType.YEAR, "1970");
        DocumentFact added =
                new TestPaper("1", "life_insurance_value", PRIMARY)
                        .francs("tax_value", "0.01")
                        .word("end_year", ValueType.YEAR, "1970")
                        .build();

        assertSum("0.01", added);
        DocumentFact mixed = paper.build();
        assertOpen(
                1,
                new DocumentFact(
                        mixed.documentId(),
                        mixed.documentTypeId(),
                        mixed.personId(),
                        mixed.issuer(),
                        mixed.issuerChecked(),
                        List.of(mixed.values().getFirst(), added.values().getFirst())));
    }

    /** A debt has no number, so two rows can be one debt and its total. */
    @Test
    void twoDebtsOnOnePaperAreOpen() {
        TestPaper loans = new TestPaper("1", "debt_statement", PRIMARY);
        creditor(loan(loans.row(1), "0.01"), "TEST-1");
        assertEquals(0, overview(loans.build()).uncheckedValues());
        assertOpen(2, creditor(loan(loans.row(2), "0.02"), "TEST-2"));
    }

    @Test
    void theDebtOfOnePersonAndTheInterestOfAnotherAreOpen() {
        for (boolean hasRow : List.of(true, false)) {
            TestPaper paper = new TestPaper("1", "debt_statement", PRIMARY);
            (hasRow ? paper.row(1) : paper)
                    .francs("debt", "0.01")
                    .francs("interest", "0.00", PARTNER);
            assertOpen(2, paper);
        }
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

    /** One row has no start, so the start of the other one tells no second paper apart. */
    @Test
    void aYearThatOnlyOneRowHasProvesNothing() {
        TestPaper two = new TestPaper("1", "life_insurance_value", PRIMARY).issuer("TEST insurer");
        two.row(1)
                .francs("tax_value", "0.01")
                .word("end_year", ValueType.YEAR, "1970")
                .word("start_year", ValueType.YEAR, "1960");
        two.row(2).francs("tax_value", "0.02").word("end_year", ValueType.YEAR, "1971");
        TestPaper other =
                new TestPaper("2", "life_insurance_value", PRIMARY)
                        .issuer("TEST insurer")
                        .francs("tax_value", "0.02")
                        .word("start_year", ValueType.YEAR, "1961");

        assertSum("0.03", two);
        assertEquals(Map.of(), totals(overview(two.build(), other.build())));
    }

    private static void assertOpen(int uncheckedValues, TestPaper paper) {
        assertOpen(uncheckedValues, paper.build());
    }

    private static void assertOpen(int uncheckedValues, DocumentFact paper) {
        assertEquals(Map.of(), totals(overview(paper)));
        assertEquals(uncheckedValues, overview(paper).uncheckedValues());
    }

    private static void assertSum(String assets, TestPaper paper) {
        assertSum(assets, paper.build());
    }

    private static void assertSum(String assets, DocumentFact paper) {
        assertEquals(new BigDecimal(assets), totals(overview(paper)).get("assets"));
        assertEquals(0, overview(paper).uncheckedValues());
    }

    private static TestPaper loan(TestPaper paper, String debt) {
        return paper.francs("debt", debt).francs("interest", "0.00");
    }

    private static TestPaper account(TestPaper paper) {
        return account(paper, "0.02");
    }

    private static TestPaper account(TestPaper paper, String balance) {
        return paper.francs("tax_value", balance).francs("interest_gross", "0.00");
    }

    private static DocumentFact twoAccounts(String first, String second) {
        TestPaper paper = new TestPaper("1", "bank_interest_statement", PRIMARY);
        number(account(paper.row(1), "0.01"), first);
        number(account(paper.row(2), "0.01"), second);
        return paper.build();
    }

    private static TestPaper number(TestPaper paper, String number) {
        return paper.word("account_last4", ValueType.IDENTIFIER, number);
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
