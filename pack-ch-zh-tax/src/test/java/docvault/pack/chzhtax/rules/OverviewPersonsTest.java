package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.OverviewPapers.overview;
import static docvault.pack.chzhtax.rules.OverviewPapers.totals;
import static docvault.pack.chzhtax.rules.TestYear.PARTNER;
import static docvault.pack.chzhtax.rules.TestYear.PRIMARY;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.Overview;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** T-PAC-02: on a paper of two persons, each needs the own amounts (docs/spec/07, 9.1). */
@Covers("FR-87")
class OverviewPersonsTest {

    /** Else the reduction of the partner would come off the premium of the other one. */
    @Test
    void aReductionWithoutThePremiumOfItsPersonIsOpen() {
        TestPaper paper =
                premiums("false")
                        .francs("premiums_health", "0.02")
                        .francs("premium_reduction", "0.01")
                        .francs("premium_reduction", "0.01", PARTNER);
        assertOpen(paper);
        assertTotal("insurance", "0.02", 0, paper.francs("premiums_health", "0.02", PARTNER));
    }

    /** "No" says that there is a reduction. 0 is a valid answer for one of the two. */
    @Test
    void aPremiumWithoutTheReductionOfItsPersonIsOpen() {
        TestPaper paper =
                premiums("false")
                        .francs("premiums_health", "0.02")
                        .francs("premiums_health", "0.02", PARTNER)
                        .francs("premium_reduction", "0.01");
        assertOpen(paper);
        assertTotal("insurance", "0.03", 0, paper.francs("premium_reduction", "0.00", PARTNER));
    }

    /** The premium has the reduction already, so the other premium counts. */
    @Test
    void aMissingPremiumIsCountedAlsoIfNothingComesOff() {
        TestPaper paper =
                premiums("true")
                        .francs("premiums_health", "0.02")
                        .francs("premium_reduction", "0.01")
                        .francs("premium_reduction", "0.01", PARTNER);
        assertTotal("insurance", "0.02", 1, paper);
        assertTotal("insurance", "0.03", 0, paper.francs("premiums_health", "0.01", PARTNER));
    }

    @Test
    void aRefundWithoutTheBillOfItsPersonIsOpen() {
        TestPaper paper =
                bill().francs("amount_total", "0.05")
                        .francs("amount_reimbursed", "0.01")
                        .francs("amount_reimbursed", "0.01", PARTNER);
        assertOpen(paper);
        assertTotal("deduction_health", "0.04", 0, paper.francs("amount_total", "0.01", PARTNER));
    }

    /** Two refunds are enough for two persons only if each has one. */
    @Test
    void twoRefundsOfOnePersonAreNotEnoughForTwo() {
        TestPaper paper =
                bill().francs("amount_total", "0.02")
                        .francs("amount_total", "0.02", PARTNER)
                        .francs("amount_reimbursed", "0.00")
                        .francs("amount_reimbursed", "0.01");
        assertOpen(paper);
        assertTotal(
                "deduction_health", "0.03", 0, paper.francs("amount_reimbursed", "0.00", PARTNER));
    }

    @Test
    void aPartOfOthersWithoutTheCourseOfItsPersonIsOpen() {
        TestPaper paper =
                new TestPaper("1", "education_cost", PRIMARY)
                        .francs("amount", "0.02")
                        .francs("paid_by_others", "0.00")
                        .francs("paid_by_others", "0.01", PARTNER);
        assertOpen(paper);
        assertTotal("deduction_other", "0.03", 0, paper.francs("amount", "0.02", PARTNER));
    }

    /** Nothing comes off here, so the amounts that were read count. */
    @Test
    void aMissingOwnShareOfOnePersonIsCounted() {
        TestPaper paper =
                new TestPaper("1", "health_costs_overview", PRIMARY)
                        .francs("own_share_total", "0.02")
                        .francs("not_covered", "0.01", PARTNER);
        assertTotal("deduction_health", "0.03", 1, paper);
        assertTotal(
                "deduction_health", "0.04", 0, paper.francs("own_share_total", "0.01", PARTNER));
    }

    /** Two numbers that nobody could read say nothing about the bills of two persons. */
    @Test
    void twoUnreadNumbersAreNotOneBill() {
        Overview found = overview(withUnreadNumber("1", PRIMARY), withUnreadNumber("2", PARTNER));
        assertEquals(Map.of("insurance", new BigDecimal("0.02")), totals(found));
        assertEquals(0, found.uncheckedValues());
    }

    private static DocumentFact withUnreadNumber(String name, UUID person) {
        ValueFact number =
                new ValueFact(
                        TestYear.id("TEST-number-" + name),
                        "ch-zh-tax.invoice_number",
                        ValueType.IDENTIFIER,
                        "",
                        Optional.empty(),
                        ValueState.UNCLEAR,
                        Optional.empty(),
                        Optional.empty());
        DocumentFact paper =
                new TestPaper(name, "health_premiums", person)
                        .issuer("TEST insurer")
                        .francs("premiums_health", "0.01")
                        .build();
        return new DocumentFact(
                paper.documentId(),
                paper.documentTypeId(),
                paper.personId(),
                paper.issuer(),
                Stream.concat(paper.values().stream(), Stream.of(number)).toList());
    }

    private static void assertOpen(TestPaper paper) {
        Overview found = overview(paper.build());
        assertEquals(Map.of(), totals(found));
        assertEquals(1, found.uncheckedValues());
    }

    private static void assertTotal(
            String section, String amount, int uncheckedValues, TestPaper paper) {
        Overview found = overview(paper.build());
        assertEquals(Map.of(section, new BigDecimal(amount)), totals(found));
        assertEquals(uncheckedValues, found.uncheckedValues());
    }

    private static TestPaper premiums(String included) {
        return new TestPaper("1", "health_premiums", PRIMARY)
                .word("reduction_included", ValueType.YES_NO, included);
    }

    private static TestPaper bill() {
        return new TestPaper("1", "medical_bill", PRIMARY)
                .word("in_insurer_overview", ValueType.YES_NO, "false");
    }
}
