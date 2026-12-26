package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.AssetYear.assertDoubt;
import static docvault.pack.chzhtax.rules.AssetYear.assertReady;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Step;
import docvault.pack.api.ValueType;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** T-PAC-04: the rules C06, C25 and C26 (docs/spec/07, 10.4). */
@Covers({"FR-80", "FR-81"})
class TotalRulesTest {

    private static final String INCOME = "income.199";
    private static final String DEDUCTIONS = "deductions.299.state";
    private static final String NET = "income_total.310.state";
    private static final String NET_FEDERAL = "income_total.310.federal";
    private static final List<String> ENDINGS = List.of(".state", ".federal");

    /** A couple that has nothing else to declare. */
    private static AssetYear couple() {
        return AssetYear.couple().says("complete_income", "YES").says("complete_deductions", "YES");
    }

    private static List<String> operations(AssetYear year, String line) {
        return year.guide().get(line).steps().stream().map(Step::operation).toList();
    }

    /** An empty line is not 0, and so is an empty total. */
    @Test
    void anEmptyYearHasNoTotal() {
        AssetYear year = couple();
        for (String line : List.of(INCOME, DEDUCTIONS, NET, NET_FEDERAL)) {
            assertEquals(GuideFieldState.EMPTY, year.stateOf(line), line);
            assertEquals("-", year.amountOf(line), line);
        }
    }

    /** As on paper: each line is rounded, and then they are added. */
    @Test
    void theIncomeIsTheSumOfItsRoundedLines() {
        AssetYear year =
                couple().amount("line_140", "10.50")
                        .amount("line_142", "1.50")
                        .amount("line_163", "1.00");

        assertReady(year, INCOME, "14");
        assertEquals("total_compare", year.noteOf(INCOME));
        assertEquals(
                List.of("round_to_francs", "round_to_francs", "add_amounts"),
                operations(year, INCOME));
        for (String ending : ENDINGS) {
            assertReady(year, "income_total.199" + ending, "14");
            assertReady(year, "income_total.310" + ending, "14");
            assertEquals("total_compare", year.noteOf("income_total.310" + ending));
            assertEquals(GuideFieldState.EMPTY, year.stateOf("income_total.299" + ending));
        }
    }

    /** The limits of a party donation differ, so each column has its own total. */
    @Test
    void eachColumnHasItsOwnDeductions() {
        AssetYear year =
                couple().amount("line_140", "50000")
                        .amount("line_280", "1000")
                        .document(
                                new TestPaper("party", "donation_receipt", TestYear.PRIMARY)
                                        .francs("amount", "21000")
                                        .word("receiver_kind", ValueType.TEXT, "PARTY")
                                        .word("date", ValueType.DATE, "1970-01-01")
                                        .build());

        assertReady(year, DEDUCTIONS, "22000");
        assertReady(year, "deductions.299.federal", "11600");
        assertReady(year, "income_total.299.state", "22000");
        assertReady(year, "income_total.299.federal", "11600");
        assertReady(year, NET, "28000");
        assertReady(year, NET_FEDERAL, "38400");
        assertEquals(List.of("income_less_deductions"), operations(year, NET));
    }

    /** Line 262 says what was really paid. The deduction itself is in line 260. */
    @Test
    void whatWasReallyPaidIsNotCountedAgain() {
        AssetYear year =
                couple().says("pension_fund_p1", "YES")
                        .amount("line_262", "100")
                        .amount("line_260", "50");

        assertEquals("50", year.amountOf(DEDUCTIONS));
    }

    @Test
    void anUncheckedLineKeepsTheTotalsFromReady() {
        AssetYear year =
                couple().amount("line_140", "10")
                        .paper(
                                "bank_tax_statement",
                                "tax_value_total=0.00",
                                "income_a=1.00?",
                                "income_b=0.00");
        for (String line : List.of(INCOME, "income_total.199.state", "income_total.199.federal")) {
            assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf(line), line);
            assertEquals("11", year.amountOf(line), line);
        }
        // The interest of savings (C16) is open too, so nobody knows the deductions yet.
        assertDoubt(year, NET, year.noteOf(DEDUCTIONS));
        assertEquals("-", year.amountOf(NET));
    }

    /** A total without the open part would look complete. */
    @Test
    void aLineWithoutAnAmountLeavesTheTotalOpen() {
        AssetYear income =
                couple().amount("line_140", "10")
                        .paper("bank_interest_statement", "tax_value=0.00");
        for (String line : List.of(INCOME, NET, NET_FEDERAL)) {
            assertDoubt(income, line, "list_open");
            assertEquals("-", income.amountOf(line), line);
        }

        AssetYear both =
                couple().amount("line_140", "10")
                        .amount("line_280", "1")
                        .paper("unsupported_tax_paper");
        for (String line : List.of(INCOME, DEDUCTIONS, "deductions.299.federal", NET)) {
            assertDoubt(both, line, "part_missing");
            assertEquals("-", both.amountOf(line), line);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"complete_income", "complete_deductions", "full_year_zurich"})
    void withoutTheAnswerTheNetIncomeIsNotReady(String entry) {
        AssetYear year = couple().amount("line_140", "10").amount("line_280", "1");
        assertReady(year, NET, "9");

        year.without(entry);
        assertDoubt(year, NET, "answer_missing");
        assertDoubt(year, NET_FEDERAL, "answer_missing");
        if (!entry.equals("complete_deductions")) {
            assertDoubt(year, INCOME, "answer_missing");
        }
        if (!entry.equals("complete_income")) {
            assertDoubt(year, DEDUCTIONS, "answer_missing");
        }
        assertDoubt(year.says(entry, "TEST-text"), NET, "answer_missing");
    }

    /** Nobody knows if the other side is empty or forgotten. */
    @Test
    void oneSideAloneNeedsTheWordOfTheUser() {
        AssetYear income = couple().amount("line_140", "10").without("complete_deductions");
        assertReady(income, INCOME, "10");
        assertDoubt(income, NET, "answer_missing");
        assertEquals("-", income.amountOf(NET));
        assertReady(income.says("complete_deductions", "YES"), NET, "10");

        AssetYear deductions = couple().amount("line_280", "1").without("complete_income");
        assertReady(deductions, DEDUCTIONS, "1");
        assertDoubt(deductions, NET, "answer_missing");
        assertEquals("-", deductions.amountOf(NET));
    }

    @Test
    void aNetIncomeBelowZeroIsAQuestion() {
        AssetYear year = couple().amount("line_140", "1").amount("line_280", "2");
        for (String line : List.of(NET, NET_FEDERAL)) {
            assertDoubt(year, line, "deductions_above_income");
            assertEquals("-1", year.amountOf(line));
        }
        assertReady(couple().amount("line_140", "2").amount("line_280", "2"), NET, "0");
    }

    @Test
    void anAmountInAnotherCurrencyIsNotAdded() {
        AssetYear year = couple().amount("line_140", "10").amount("line_142", "0.01", "EUR");

        assertDoubt(year, INCOME, "list_not_francs");
        assertEquals("-", year.amountOf(INCOME));
        assertDoubt(year, NET, "list_not_francs");
    }
}
