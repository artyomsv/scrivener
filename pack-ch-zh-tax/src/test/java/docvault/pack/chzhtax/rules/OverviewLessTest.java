package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.OverviewPapers.overview;
import static docvault.pack.chzhtax.rules.OverviewPapers.section;
import static docvault.pack.chzhtax.rules.OverviewPapers.totals;
import static docvault.pack.chzhtax.rules.OverviewPapers.unchecked;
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

/** T-PAC-02: refunds, reductions and a purchase that two papers show (docs/spec/07, 9.1). */
@Covers("FR-87")
class OverviewLessTest {

    @Test
    void aRefundMakesTheHealthCostsSmaller() {
        assertTotal("deduction_health", "0.01", bill("false").build());
        assertNoTotal(0, bill("true").build());
        assertNoTotal(1, unchecked(bill("false").build(), "in_insurer_overview"));
    }

    /** With the amount alone, the costs would look too high. */
    @Test
    void anAmountThatComesOffCountsTogetherWithItsPaper() {
        for (String field : List.of("amount_total", "amount_reimbursed")) {
            assertNoTotal(1, unchecked(bill("false").build(), field));
        }
        for (String field : List.of("amount", "paid_by_others")) {
            assertNoTotal(1, unchecked(course().build(), field));
        }
        for (String field : List.of("premiums_health", "premium_reduction")) {
            assertNoTotal(1, unchecked(premiums("false").build(), field));
        }
    }

    @Test
    void aMissingRefundIsNot0() {
        TestPaper bill =
                new TestPaper("1", "medical_bill", TestYear.PRIMARY)
                        .francs("amount_total", "0.02")
                        .word("in_insurer_overview", ValueType.YES_NO, "false");
        assertNoTotal(1, bill.build());
        assertTotal("deduction_health", "0.02", bill.francs("amount_reimbursed", "0.00").build());

        TestPaper course =
                new TestPaper("1", "education_cost", TestYear.PRIMARY).francs("amount", "0.02");
        assertNoTotal(1, course.build());
        assertTotal("deduction_other", "0.02", course.francs("paid_by_others", "0.00").build());
    }

    @Test
    void aRefundAboveTheCostsIsOpen() {
        TestPaper bill =
                new TestPaper("1", "medical_bill", TestYear.PRIMARY)
                        .francs("amount_total", "0.01")
                        .francs("amount_reimbursed", "0.02")
                        .word("in_insurer_overview", ValueType.YES_NO, "false");

        assertNoTotal(1, bill.build());
    }

    /** For example a part and the total. Both would make the sum too low. */
    @Test
    void anAmountThatComesOffTwiceIsOpen() {
        TestPaper bill =
                new TestPaper("1", "medical_bill", TestYear.PRIMARY)
                        .francs("amount_total", "0.05")
                        .francs("amount_reimbursed", "0.01")
                        .word("in_insurer_overview", ValueType.YES_NO, "false");
        assertTotal("deduction_health", "0.04", bill.build());
        assertNoTotal(1, bill.francs("amount_reimbursed", "0.01").build());
        assertNoTotal(
                1, course().francs("amount", "0.00").francs("paid_by_others", "0.01").build());
        assertNoTotal(1, premiums("false").francs("premium_reduction", "0.01").build());
        // The premium has it already, so nothing comes off twice.
        assertTotal(
                "insurance", "0.02", premiums("true").francs("premium_reduction", "0.01").build());
    }

    /** One insurer can show the same reduction beside the health and the accident premium. */
    @Test
    void oneReductionOnTwoPapersIsOpen() {
        DocumentFact health = premiums("false").issuer("TEST insurer").build();
        DocumentFact accident =
                new TestPaper("2", "health_premiums", TestYear.PRIMARY)
                        .issuer("TEST insurer")
                        .francs("premiums_accident", "0.02")
                        .francs("premium_reduction", "0.01")
                        .word("reduction_included", ValueType.YES_NO, "false")
                        .build();

        assertNoTotal(2, health, accident);
    }

    /** The bill of two persons with one refund: nobody knows what comes off for the other. */
    @Test
    void aRefundForOneOfTwoPersonsIsNotEnough() {
        TestPaper bill =
                new TestPaper("1", "medical_bill", TestYear.PRIMARY)
                        .francs("amount_total", "0.02")
                        .francs("amount_total", "0.02", TestYear.PARTNER)
                        .francs("amount_reimbursed", "0.01")
                        .word("in_insurer_overview", ValueType.YES_NO, "false");
        assertNoTotal(1, bill.build());
        assertTotal(
                "deduction_health",
                "0.03",
                bill.francs("amount_reimbursed", "0.00", TestYear.PARTNER).build());
    }

    /** "No" says that there is a reduction, and nobody read it. */
    @Test
    void aPaperThatSpeaksOfAReductionNeedsItsAmount() {
        assertNoTotal(1, premiumWithout("false"));
        assertNoTotal(2, unchecked(premiumWithout("false"), "reduction_included"));
        assertNoTotal(2, unchecked(premiumWithout("true"), "reduction_included"));
        assertTotal("insurance", "0.02", premiumWithout("true"));
    }

    /** Else the reduction would come off twice. */
    @Test
    void aReductionThatThePremiumHasAlreadyTakesNothingOff() {
        assertTotal("insurance", "0.01", premiums("false").build());
        assertTotal("insurance", "0.02", premiums("true").build());
        assertNoTotal(1, unchecked(premiums("false").build(), "reduction_included"));
    }

    /** A paper without a reduction does not have to say anything about it. */
    @Test
    void onePremiumDoesNotWaitForTheOther() {
        DocumentFact paper =
                new TestPaper("1", "health_premiums", TestYear.PRIMARY)
                        .francs("premiums_health", "0.02")
                        .francs("premiums_accident", "0.01")
                        .build();
        Overview found = overview(unchecked(paper, "premiums_accident"));

        assertEquals(Map.of("insurance", new BigDecimal("0.02")), totals(found));
        assertEquals(1, found.uncheckedValues());
    }

    @Test
    void aReductionOnItsOwnPaperComesOffTheSum() {
        DocumentFact reduction =
                new TestPaper("reduction", "health_premiums", TestYear.PRIMARY)
                        .francs("premium_reduction", "0.01")
                        .word("reduction_included", ValueType.YES_NO, "false")
                        .build();
        DocumentFact premium =
                new TestPaper("premium", "health_premiums", TestYear.PRIMARY)
                        .francs("premiums_health", "0.02")
                        .build();

        Overview found = overview(reduction, premium);
        assertEquals(Map.of("insurance", new BigDecimal("0.01")), totals(found));
        // Nobody read a premium on the first paper, and one can be there.
        assertEquals(1, found.uncheckedValues());
    }

    @Test
    void aSectionBelow0IsOpen() {
        DocumentFact paper =
                new TestPaper("1", "health_premiums", TestYear.PRIMARY)
                        .francs("premium_reduction", "0.01")
                        .word("reduction_included", ValueType.YES_NO, "false")
                        .build();

        assertNoTotal(1, paper);
        assertEquals(1, section(overview(paper), "insurance").valueIds().size());
    }

    /** The employer can have taken the same purchase from the salary. */
    @Test
    void aPurchaseThatTheSalaryHasTooIsOpen() {
        assertTotal("deduction_provision", "0.01", purchase());
        for (DocumentFact other :
                List.of(salary("0.00", TestYear.PRIMARY), salary("0.01", TestYear.PARTNER))) {
            Overview both = overview(purchase(), other);
            assertEquals(new BigDecimal("0.01"), totals(both).get("deduction_provision"));
            assertEquals(0, both.uncheckedValues());
        }

        DocumentFact paper = purchase();
        Overview found = overview(paper, salary("0.01", TestYear.PRIMARY));
        assertEquals(Map.of("income_work", new BigDecimal("0.00")), totals(found));
        assertEquals(1, found.uncheckedValues());
        assertEquals(
                List.of(paper.values().getFirst().valueId()),
                section(found, "deduction_provision").valueIds());
    }

    private static void assertTotal(String section, String amount, DocumentFact... papers) {
        Overview found = overview(papers);
        assertEquals(Map.of(section, new BigDecimal(amount)), totals(found));
        assertEquals(0, found.uncheckedValues());
    }

    private static void assertNoTotal(int uncheckedValues, DocumentFact... papers) {
        Overview found = overview(papers);
        assertEquals(Map.of(), totals(found));
        assertEquals(uncheckedValues, found.uncheckedValues());
    }

    private static TestPaper bill(String inOverview) {
        return new TestPaper("1", "medical_bill", TestYear.PRIMARY)
                .francs("amount_total", "0.02")
                .francs("amount_reimbursed", "0.01")
                .word("in_insurer_overview", ValueType.YES_NO, inOverview);
    }

    private static TestPaper course() {
        return new TestPaper("1", "education_cost", TestYear.PRIMARY)
                .francs("amount", "0.02")
                .francs("paid_by_others", "0.01");
    }

    private static TestPaper premiums(String included) {
        return new TestPaper("1", "health_premiums", TestYear.PRIMARY)
                .francs("premiums_health", "0.02")
                .francs("premium_reduction", "0.01")
                .word("reduction_included", ValueType.YES_NO, included);
    }

    private static DocumentFact premiumWithout(String included) {
        return new TestPaper("1", "health_premiums", TestYear.PRIMARY)
                .francs("premiums_health", "0.02")
                .word("reduction_included", ValueType.YES_NO, included)
                .build();
    }

    private static DocumentFact purchase() {
        return new TestPaper("1", "pension_fund_purchase", TestYear.PRIMARY)
                .francs("amount", "0.01")
                .build();
    }

    private static DocumentFact salary(String purchase, UUID person) {
        return new TestPaper("2", "salary_certificate", person)
                .francs("net_salary", "0.00")
                .francs("pension_fund_purchase", purchase)
                .build();
    }
}
