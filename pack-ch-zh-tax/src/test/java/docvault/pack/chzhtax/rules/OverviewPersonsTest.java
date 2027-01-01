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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * T-PAC-02: on a paper of two persons, each needs the own amounts (docs/spec/07, 9.1). Each amount
 * has its name here. What happens without one is in {@link OverviewNamesTest}.
 */
@Covers("FR-87")
class OverviewPersonsTest {

    /** Else the reduction of the partner would come off the premium of the other one. */
    @Test
    void aReductionWithoutThePremiumOfItsPersonIsOpen() {
        TestPaper paper =
                premiums("false")
                        .francs("premiums_health", "0.02", PRIMARY)
                        .francs("premium_reduction", "0.01", PRIMARY)
                        .francs("premium_reduction", "0.01", PARTNER);
        assertOpen(paper);
        assertTotal("insurance", "0.02", paper.francs("premiums_health", "0.02", PARTNER));
    }

    /** "No" says that there is a reduction. 0 is a valid answer for one of the two. */
    @Test
    void aPremiumWithoutTheReductionOfItsPersonIsOpen() {
        TestPaper paper =
                premiums("false")
                        .francs("premiums_health", "0.02", PRIMARY)
                        .francs("premiums_health", "0.02", PARTNER)
                        .francs("premium_reduction", "0.01", PRIMARY);
        assertOpen(paper);
        assertTotal("insurance", "0.03", paper.francs("premium_reduction", "0.00", PARTNER));
    }

    /** The premium has the reduction already, and still one premium was not read. */
    @Test
    void aMissingPremiumIsOpenAlsoIfNothingComesOff() {
        TestPaper paper =
                premiums("true")
                        .francs("premiums_health", "0.02", PRIMARY)
                        .francs("premium_reduction", "0.01", PRIMARY)
                        .francs("premium_reduction", "0.01", PARTNER);
        assertOpen(paper);
        assertTotal("insurance", "0.03", paper.francs("premiums_health", "0.01", PARTNER));
    }

    /** Else the rest below 0 of one person makes the amount of the other one smaller. */
    @Test
    void aRestBelow0OfOnePersonIsOpen() {
        for (String refund : List.of("0.01", "0.02")) {
            boolean isRight = refund.equals("0.01");
            for (TestPaper paper :
                    List.of(
                            two(bill(), "amount_total", "amount_reimbursed", refund),
                            two(
                                    new TestPaper("1", "education_cost", PRIMARY),
                                    "amount",
                                    "paid_by_others",
                                    refund),
                            two(
                                    premiums("false"),
                                    "premiums_health",
                                    "premium_reduction",
                                    refund))) {
                Overview found = overview(paper.build());
                assertEquals(
                        isRight ? List.of(new BigDecimal("0.05")) : List.of(),
                        List.copyOf(totals(found).values()));
                assertEquals(isRight ? 0 : 1, found.uncheckedValues());
            }
        }
    }

    @Test
    void aRefundWithoutTheBillOfItsPersonIsOpen() {
        TestPaper paper =
                bill().francs("amount_total", "0.05", PRIMARY)
                        .francs("amount_reimbursed", "0.01", PRIMARY)
                        .francs("amount_reimbursed", "0.01", PARTNER);
        assertOpen(paper);
        assertTotal("deduction_health", "0.04", paper.francs("amount_total", "0.01", PARTNER));
    }

    /** Two refunds are enough for two persons only if each has one. */
    @Test
    void twoRefundsOfOnePersonAreNotEnoughForTwo() {
        TestPaper paper =
                bill().francs("amount_total", "0.02", PRIMARY)
                        .francs("amount_total", "0.02", PARTNER)
                        .francs("amount_reimbursed", "0.00", PRIMARY)
                        .francs("amount_reimbursed", "0.01", PRIMARY);
        assertOpen(paper);
        // One person has two refunds, and nobody knows if one of them is the sum.
        assertOpen(paper.francs("amount_reimbursed", "0.00", PARTNER));
    }

    @Test
    void aPartOfOthersWithoutTheCourseOfItsPersonIsOpen() {
        TestPaper paper =
                new TestPaper("1", "education_cost", PRIMARY)
                        .francs("amount", "0.02", PRIMARY)
                        .francs("paid_by_others", "0.00", PRIMARY)
                        .francs("paid_by_others", "0.01", PARTNER);
        assertOpen(paper);
        assertTotal("deduction_other", "0.03", paper.francs("amount", "0.02", PARTNER));
    }

    /** The word of one person says nothing about the amount of the other one. */
    @Test
    void aWordOfOnePersonDecidesOnlyForThisPerson() {
        for (String included : List.of("true", "false")) {
            TestPaper paper =
                    new TestPaper("1", "health_premiums", PRIMARY)
                            .francs("premiums_health", "0.02", PRIMARY)
                            .francs("premium_reduction", "0.01", PRIMARY)
                            .francs("premiums_health", "0.02", PARTNER)
                            .francs("premium_reduction", "0.01", PARTNER);
            assertOpen(withWord(paper.build(), "reduction_included", included, PARTNER));
        }
        for (String direct : List.of("true", "false")) {
            TestPaper paper =
                    new TestPaper("1", "daily_allowance", PRIMARY)
                            .francs("amount", "0.01", PRIMARY)
                            .francs("amount", "0.01", PARTNER);
            assertOpen(withWord(paper.build(), "paid_directly", direct, PARTNER));
        }
    }

    @Test
    void aMissingOwnShareOfOnePersonIsOpen() {
        TestPaper paper =
                new TestPaper("1", "health_costs_overview", PRIMARY)
                        .francs("own_share_total", "0.02", PRIMARY)
                        .francs("not_covered", "0.01", PARTNER);
        assertOpen(paper);
        assertTotal("deduction_health", "0.04", paper.francs("own_share_total", "0.01", PARTNER));
    }

    /** Two numbers that nobody could read say nothing about the bills of two persons. */
    @Test
    void twoUnreadNumbersAreNotOneBill() {
        Overview found = overview(withUnreadNumber("1", PRIMARY), withUnreadNumber("2", PARTNER));
        assertEquals(Map.of("insurance", new BigDecimal("0.02")), totals(found));
        assertEquals(0, found.uncheckedValues());
    }

    private static DocumentFact withUnreadNumber(String name, UUID person) {
        DocumentFact paper =
                new TestPaper(name, "health_premiums", person)
                        .issuer("TEST insurer")
                        .francs("premiums_health", "0.01")
                        .build();
        return with(paper, "invoice_number", "", ValueState.UNCLEAR, person);
    }

    private static DocumentFact withWord(
            DocumentFact paper, String field, String word, UUID person) {
        return with(paper, field, word, ValueState.CHECKED, person);
    }

    private static DocumentFact with(
            DocumentFact paper, String field, String text, ValueState state, UUID person) {
        ValueFact word =
                new ValueFact(
                        TestYear.id("TEST-word-" + paper.documentId()),
                        "ch-zh-tax." + field,
                        ValueType.TEXT,
                        text,
                        Optional.empty(),
                        state,
                        Optional.of(person)
                                .filter(one -> !paper.personId().equals(Optional.of(one))),
                        Optional.empty());
        return new DocumentFact(
                paper.documentId(),
                paper.documentTypeId(),
                paper.personId(),
                paper.issuer(),
                paper.issuerChecked(),
                Stream.concat(paper.values().stream(), Stream.of(word)).toList());
    }

    private static void assertOpen(TestPaper paper) {
        assertOpen(paper.build());
    }

    private static void assertOpen(DocumentFact paper) {
        Overview found = overview(paper);
        assertEquals(Map.of(), totals(found));
        assertEquals(1, found.uncheckedValues());
    }

    private static void assertTotal(String section, String amount, TestPaper paper) {
        Overview found = overview(paper.build());
        assertEquals(Map.of(section, new BigDecimal(amount)), totals(found));
        assertEquals(0, found.uncheckedValues());
    }

    /** 0.05 and 0.00 for the first person, 0.01 and this amount for the second one. */
    private static TestPaper two(TestPaper paper, String field, String less, String amount) {
        return paper.francs(field, "0.05", PRIMARY)
                .francs(less, "0.00", PRIMARY)
                .francs(field, "0.01", PARTNER)
                .francs(less, amount, PARTNER);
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
