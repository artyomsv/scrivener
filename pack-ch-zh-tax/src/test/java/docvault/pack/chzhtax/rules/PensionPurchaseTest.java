package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.PensionAsserts.assertAmount;
import static docvault.pack.chzhtax.rules.PensionAsserts.assertDoubt;
import static docvault.pack.chzhtax.rules.PensionAsserts.assertReady;
import static docvault.pack.chzhtax.rules.PensionAsserts.assertRefused;
import static docvault.pack.chzhtax.rules.PensionAsserts.bought;
import static docvault.pack.chzhtax.rules.PensionAsserts.paid;
import static docvault.pack.chzhtax.rules.PensionAsserts.salary;
import static docvault.pack.chzhtax.rules.PensionAsserts.withoutFund;
import static docvault.pack.chzhtax.rules.PensionCase.CENT;
import static docvault.pack.chzhtax.rules.PensionCase.INCOME;
import static docvault.pack.chzhtax.rules.PensionCase.LARGE;
import static docvault.pack.chzhtax.rules.PensionCase.PURCHASE;
import static docvault.pack.chzhtax.rules.PensionCase.SMALL;
import static docvault.pack.chzhtax.rules.PensionCase.money;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.ValueFact;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-PAC-04 and T-PAC-03 for the rules C15 and C19, by the guide 2026, page 14, number 14, and page
 * 15, number 16.1, and by BVV 3, article 7a.
 */
@Covers({"FR-80", "FR-81"})
class PensionPurchaseTest {

    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final BigDecimal ONE = BigDecimal.ONE;
    private static final BigDecimal FIVE = new BigDecimal("5");

    @Test
    void aFullPurchaseHasItsOwnLimit() {
        assertReady(ZERO, bought(CENT).line("deductions.264.state"));
        assertReady(
                PURCHASE.subtract(ONE),
                bought(PURCHASE.subtract(ONE)).line("deductions.264.federal"));
        assertReady(PURCHASE, bought(PURCHASE).line("deductions.264.state"));
        assertReady(PURCHASE, bought(PURCHASE.add(ONE)).line("deductions.264.state"));
        assertReady(PURCHASE.add(ONE), bought(PURCHASE.add(ONE)).line("deductions.276"));
        // The note does not block the line.
        assertEquals(
                Optional.of(PensionTexts.GAP_NOT_PROVEN),
                bought(PURCHASE).line("deductions.264.state").noteKey());
    }

    /** One cent is missing. The rounded line 262 reaches the limit, the payments do not. */
    @Test
    void aPurchaseWithoutTheFullOrdinaryPaymentIsRefused() {
        PensionCase small = paid(SMALL.subtract(CENT)).purchase(CENT, "2025");
        assertReady(SMALL, small.line("deductions.262"));
        assertRefused(PensionTexts.NOT_FULLY_PAID, small);

        assertRefused(
                PensionTexts.NOT_FULLY_PAID,
                withoutFund(LARGE.subtract(CENT), INCOME).purchase(CENT, "2025"));
        assertReady(
                ONE, withoutFund(LARGE, INCOME).purchase(ONE, "2025").line("deductions.264.state"));
        assertRefused(PensionTexts.NOT_FULLY_PAID, PensionCase.single().purchase(ONE, "2025"));
    }

    @Test
    void anOwnEntryCanBeTheOrdinaryPayment() {
        PensionCase own = PensionCase.single().purchase(ONE, "2025").own("line_262", SMALL);
        assertReady(ONE, own.line("deductions.264.state"));

        own.without("line_262").own("line_262", SMALL.subtract(CENT));
        assertRefused(PensionTexts.NOT_FULLY_PAID, own);
    }

    /** With 20% of the salary paid, another income would leave a rest of the limit open. */
    @Test
    void otherIncomeCanMakeTheOrdinaryPaymentTooSmall() {
        PensionCase atLimit =
                withoutFund(LARGE.subtract(ONE), INCOME.subtract(FIVE)).purchase(ONE, "2025");
        assertReady(ONE, atLimit.line("deductions.264.state"));

        assertEquals(
                GuideFieldState.NEEDS_CHECK,
                atLimit.own("line_140", CENT).line("deductions.264.state").state());
        assertEquals(Optional.empty(), atLimit.line("deductions.264.state").amount());
    }

    @ParameterizedTest
    @ValueSource(strings = {"2024", "2026", "2027", "TEST-text", "02025"})
    void anotherYearOfTheGapIsRefused(String gap) {
        assertRefused(PensionTexts.PURCHASE_YEAR, paid(SMALL).purchase(ONE, gap));
    }

    @Test
    void aGapWithoutAYearOrFilledTwiceIsRefused() {
        assertRefused(
                PensionTexts.PURCHASE_YEAR,
                paid(SMALL)
                        .paper(
                                "pillar3a_certificate",
                                TestYear.PRIMARY,
                                Map.of("paid_purchase", money(ONE))));
        assertRefused(PensionTexts.PURCHASE_YEAR, bought(ONE).purchase(ONE, "2025"));
        assertRefused(PensionTexts.PURCHASE_YEAR, paid(SMALL).own("line_276", ONE));
    }

    /** For 2026 there is only one year with a gap. So these guards need a later year. */
    @Test
    void inALaterYearEachGapStillNeedsItsAmountAndItsLimitOfTenYears() {
        assertEquals(Optional.empty(), bought(ONE).purchase(ONE, "2026").checkIn(2027));
        assertEquals(
                Optional.of(PensionTexts.PURCHASE_YEAR),
                bought(ONE)
                        .paper(
                                "pillar3a_certificate",
                                TestYear.PRIMARY,
                                Map.of("purchase_for_year", "2026"))
                        .checkIn(2027));
        assertEquals(Optional.empty(), bought(ONE).checkIn(2035));
        assertEquals(Optional.of(PensionTexts.PURCHASE_YEAR), bought(ONE).checkIn(2036));
    }

    /** Line 14.3 has one deduction for two persons. */
    @Test
    void thePurchasesOfBothPersonsAreOneDeduction() {
        PensionCase both = PensionCase.couple().ordinary(SMALL).purchase(PURCHASE, "2025");
        assertReady(PURCHASE, both.line("deductions.264.state"));

        Map<String, String> full =
                Map.of(
                        "paid_ordinary", money(SMALL),
                        "paid_purchase", money(PURCHASE.add(ONE)),
                        "purchase_for_year", "2025");
        both.paper("pillar3a_certificate", TestYear.PARTNER, full);
        assertReady(PURCHASE.add(PURCHASE), both.line("deductions.264.state"));

        PensionCase one = PensionCase.couple().ordinary(SMALL).purchase(PURCHASE, "2025");
        one.paper(
                "pillar3a_certificate",
                TestYear.PARTNER,
                Map.of("paid_purchase", money(ONE), "purchase_for_year", "2025"));
        assertRefused(PensionTexts.NOT_FULLY_PAID, one);
    }

    @Test
    void aFundPurchaseCountsInFull() {
        PensionCase bought = PensionCase.single().fundPurchase(LARGE).fundPurchase(ONE);

        assertReady(LARGE.add(ONE), bought.line("deductions.280.state"));
        assertReady(LARGE.add(ONE), bought.line("deductions.280.federal"));
        assertEquals(
                Optional.of(PensionTexts.WITHDRAWAL),
                bought.line("deductions.280.state").noteKey());
    }

    @Test
    void aPurchaseInTheSalaryCertificateIsAPossibleDoubleCount() {
        PensionCase zero = salary(PensionCase.single(), "pension_fund_purchase", ZERO);
        assertReady(ONE, zero.fundPurchase(ONE).line("deductions.280.state"));

        PensionCase twice = salary(PensionCase.single(), "pension_fund_purchase", CENT);
        assertEquals(GuideFieldState.EMPTY, twice.line("deductions.280.state").state());
        GuideField line = twice.fundPurchase(ONE).line("deductions.280.state");
        assertDoubt(PensionTexts.COUNTED_TWICE, line);
        assertAmount(ONE, line);
    }

    @Test
    void onlyThePapersOfOnePersonCanCountTwice() {
        assertReady(ONE, couplePurchase(TestYear.PARTNER).line("deductions.280.state"));
        // Nobody knows whose certificate this is.
        assertDoubt(
                PensionTexts.COUNTED_TWICE,
                couplePurchase(TestYear.CHILD).line("deductions.280.state"));
    }

    @Test
    void oneUncheckedValueKeepsLine280FromReady() {
        PensionCase zero = salary(PensionCase.single(), "pension_fund_purchase", ZERO);
        zero.fundPurchase(ONE);
        assertEquals(2, zero.values().size());

        for (ValueFact value : zero.values()) {
            assertEquals(
                    GuideFieldState.NEEDS_CHECK,
                    zero.lineWithout("deductions.280.state", value).state());
        }
    }

    /** Person 1 bought, and the salary certificate of this person shows a purchase too. */
    private static PensionCase couplePurchase(UUID person) {
        return PensionCase.couple()
                .fundPurchase(ONE)
                .paper("salary_certificate", person, Map.of("pension_fund_purchase", money(CENT)));
    }
}
