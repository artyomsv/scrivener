package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.AssetYear.assertDoubt;
import static docvault.pack.chzhtax.rules.AssetYear.assertReady;
import static docvault.pack.chzhtax.rules.HealthRulesTest.net;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Money;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-04: the rules C28, C29 and C32, the lines 324, 350 and 390 (docs/spec/07, section 11). */
@Covers({"FR-80", "FR-81"})
class TaxableIncomeTest {

    private static final String GIVEN = "income_total.324.state";
    private static final String GIVEN_FEDERAL = "income_total.324.federal";
    private static final String NET = "income_total.350.state";
    private static final String TAXABLE = "income_total.390.state";
    private static final String TAXABLE_FEDERAL = "income_total.390.federal";

    private static TestPaper charity(String name) {
        return new TestPaper(name, "donation_receipt", TestYear.PRIMARY)
                .word("receiver_kind", ValueType.TEXT, "CHARITY");
    }

    private static AssetYear donated(AssetYear year, String amount) {
        return year.document(charity("charity").francs("amount", amount).build());
    }

    /** 20% of 10000 is 2000. */
    @ParameterizedTest
    @CsvSource({"99.99, 0", "100.00, 100", "1999, 1999", "2000, 2000", "2001, 2000"})
    void aDonationCountsFromTheMinimumToTheLimit(String amount, String deduction) {
        AssetYear year = donated(net("10000"), amount);
        assertReady(year, GIVEN, deduction);
        assertReady(year, GIVEN_FEDERAL, deduction);
        assertEquals("charity_donation", year.noteOf(GIVEN));
    }

    @Test
    void twoDonationsReachTheMinimumTogether() {
        AssetYear year =
                donated(net("10000"), "50")
                        .document(charity("second").francs("amount", "50").build());
        assertReady(year, GIVEN, "100");
    }

    @Test
    void aDonationThatIsNotClearIsAQuestion() {
        AssetYear twice =
                donated(net("10000"), "200")
                        .document(
                                charity("second")
                                        .francs("amount", "200")
                                        .issuer("TEST-charity-issuer")
                                        .build());
        assertDoubt(twice, GIVEN, "paper_twice");

        AssetYear before =
                net("10000")
                        .document(
                                charity("charity")
                                        .francs("amount", "200")
                                        .word("date", ValueType.DATE, "2025-12-31")
                                        .build());
        assertDoubt(before, GIVEN, "health_other_year");

        AssetYear euros =
                net("10000")
                        .document(
                                charity("charity")
                                        .money("amount", new Money(new BigDecimal("200"), "EUR"))
                                        .build());
        assertDoubt(euros, GIVEN, "income_amount_unusable");
        assertEquals("-", euros.amountOf(GIVEN));
    }

    /** Else a receipt of the last year would count in silence. */
    @ParameterizedTest
    @CsvSource({"2026-12-31, READY", "2025-12-31, NEEDS_CHECK", "2027-01-01, NEEDS_CHECK"})
    void aPartyDonationOfAnotherYearIsAQuestion(String date, GuideFieldState state) {
        AssetYear year =
                net("10000")
                        .document(
                                new TestPaper("party", "donation_receipt", TestYear.PRIMARY)
                                        .word("receiver_kind", ValueType.TEXT, "PARTY")
                                        .francs("amount", "200")
                                        .word("date", ValueType.DATE, date)
                                        .build());
        String note = state == GuideFieldState.READY ? "party_donation" : "health_other_year";
        for (String line : List.of("deductions.284.state", "deductions.284.federal")) {
            assertEquals(state, year.stateOf(line), line);
            assertEquals(note, year.noteOf(line), line);
            assertEquals("200", year.amountOf(line), line);
        }
    }

    @Test
    void theDonationOfAChildIsNotOfTheReturn() {
        AssetYear year =
                net("10000")
                        .person(TestYear.CHILD, "CHILD", 2020)
                        .document(
                                new TestPaper("child", "donation_receipt", TestYear.CHILD)
                                        .word("receiver_kind", ValueType.TEXT, "CHARITY")
                                        .francs("amount", "200")
                                        .build());
        assertDoubt(year, GIVEN, "list_other_owner");
        assertEquals("-", year.amountOf(GIVEN));
    }

    @Test
    void withoutANetIncomeADonationHasNoAmount() {
        AssetYear year = donated(AssetYear.couple(), "200");
        assertDoubt(year, GIVEN, "net_income_missing");
        assertEquals("-", year.amountOf(GIVEN));
    }

    /** The federal column has the deduction for the couple too. */
    @Test
    void theTaxableIncomeIsWhatIsLeft() {
        AssetYear year =
                donated(net("10000"), "1000")
                        .document(
                                new TestPaper("overview", "health_costs_overview", TestYear.PRIMARY)
                                        .francs("own_share_total", "700")
                                        .build());
        assertReady(year, NET, "8800");
        assertReady(year, "income_total.350.federal", "8800");
        assertReady(year, TAXABLE, "8800");
        assertReady(year, TAXABLE_FEDERAL, "6000");
        assertEquals("total_compare", year.noteOf(TAXABLE));
    }

    @Test
    void aSupportedPersonAndAChildOutsideTheHouseholdComeOff() {
        AssetYear year = net("10000").amount("line_372", "1000").amount("line_374", "500");
        assertReady(year, TAXABLE, "8500");
        assertReady(year, TAXABLE_FEDERAL, "5700");
    }

    @Test
    void theTaxableIncomeIsNeverBelowZero() {
        AssetYear year = net("2799");
        assertReady(year, TAXABLE, "2799");
        assertReady(year, TAXABLE_FEDERAL, "0");
        assertReady(net("2801"), TAXABLE_FEDERAL, "1");
    }

    /** The net income is a question then, and so is all that follows. */
    @Test
    void aNetIncomeBelowZeroStaysAQuestion() {
        AssetYear year = donated(net("100"), "200").amount("line_280", "300");
        assertDoubt(year, NET, "deductions_above_income");
        assertEquals("-200", year.amountOf(NET));
        assertEquals("0", year.amountOf(GIVEN));
        assertEquals("0", year.amountOf(TAXABLE));
        assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf(TAXABLE));
    }

    /** A total without the open part would look complete. */
    @Test
    void anOpenLineLeavesTheTotalOpen() {
        AssetYear year =
                net("10000")
                        .document(
                                new TestPaper("bill", "health_costs_overview", TestYear.PRIMARY)
                                        .build());
        for (String line : List.of(NET, TAXABLE, TAXABLE_FEDERAL)) {
            assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf(line), line);
            assertEquals("-", year.amountOf(line), line);
        }
    }

    /** The federal deduction for a couple is there also without any income. */
    @Test
    void withoutAnIncomeThereIsNoTaxableIncome() {
        assertEquals(GuideFieldState.EMPTY, AssetYear.couple().stateOf(TAXABLE));
        assertDoubt(AssetYear.couple(), TAXABLE_FEDERAL, "part_missing");
        assertEquals("-", AssetYear.couple().amountOf(TAXABLE_FEDERAL));
    }

    @Test
    void anAmountInAnotherCurrencyIsNotTakenOff() {
        AssetYear year = net("10000").amount("line_374", "500", "EUR");
        assertDoubt(year, TAXABLE, "list_not_francs");
        assertEquals("-", year.amountOf(TAXABLE));
    }
}
