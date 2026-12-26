package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.AssetYear.assertDoubt;
import static docvault.pack.chzhtax.rules.AssetYear.assertReady;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Money;
import docvault.pack.api.Step;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-04: the rule C27, form 370 and line 320 (docs/spec/07, section 11). */
@Covers({"FR-80", "FR-81"})
class HealthRulesTest {

    private static final String STATE = "income_total.320.state";
    private static final String FEDERAL = "income_total.320.federal";
    private static final List<String> BOTH = List.of(STATE, FEDERAL);

    /** A couple whose net income is this amount. */
    static AssetYear net(String income) {
        return AssetYear.couple()
                .says("complete_income", "YES")
                .says("complete_deductions", "YES")
                .amount("line_140", income);
    }

    private static TestPaper overview(String ownShare) {
        return new TestPaper("overview", "health_costs_overview", TestYear.PRIMARY)
                .francs("own_share_total", ownShare);
    }

    private static TestPaper bill(String name, UUID person, String listed) {
        return new TestPaper(name, "medical_bill", person)
                .word("cost_group", ValueType.TEXT, "DENTIST")
                .word("in_insurer_overview", ValueType.YES_NO, listed);
    }

    private static TestPaper bill(String total, String refund) {
        return bill("bill", TestYear.PRIMARY, "false")
                .francs("amount_total", total)
                .francs("amount_reimbursed", refund);
    }

    private static void assertNone(AssetYear year, String line, String note) {
        assertDoubt(year, line, note);
        assertEquals("-", year.amountOf(line), line);
    }

    @Test
    void withoutAPaperTheFormIsEmpty() {
        for (String line : List.of("health.317", "health.320.state", STATE, FEDERAL)) {
            assertEquals(GuideFieldState.EMPTY, net("10000").stateOf(line), line);
        }
    }

    /** 5% of 10000 is 500. At the limit there is nothing left, and it is 0. */
    @ParameterizedTest
    @CsvSource({"499, 0", "500, 0", "501, 1", "1500, 1000"})
    void onlyTheCostsAboveTheOwnShareCount(String costs, String deduction) {
        AssetYear year = net("10000").document(overview(costs).build());
        for (String column : List.of(".state", ".federal")) {
            assertReady(year, "health.319" + column, "500");
            assertReady(year, "health.320" + column, deduction);
            assertReady(year, "income_total.320" + column, deduction);
        }
        assertEquals("health_not_allowed", year.noteOf("health.320.state"));
    }

    /** The deduction for a party differs, and so the net income. */
    @Test
    void theOwnShareUsesLine310OfTheSameColumn() {
        AssetYear year =
                net("100000")
                        .document(
                                new TestPaper("party", "donation_receipt", TestYear.PRIMARY)
                                        .francs("amount", "21000")
                                        .word("receiver_kind", ValueType.TEXT, "PARTY")
                                        .build())
                        .document(overview("10000").build());
        assertReady(year, "health.319.state", "3950");
        assertReady(year, "health.319.federal", "4470");
        assertReady(year, STATE, "6050");
        assertReady(year, FEDERAL, "5530");
    }

    @Test
    void eachPaperGoesToItsLine() {
        AssetYear year =
                net("10000")
                        .document(overview("700").francs("not_covered", "300").build())
                        .document(bill("1000", "200").build());
        assertReady(year, "health.300", "700");
        assertReady(year, "health.302", "1000");
        assertReady(year, "health.317", "2000");
        assertReady(year, "health.308", "200");
        assertReady(year, "health.318", "200");
        assertReady(year, "health.314", "1800");
        assertReady(year, "health.313.state", "1800");
        assertReady(year, STATE, "1300");
    }

    /** Nobody knows what the bill cost in the end. 0 is an answer. */
    @Test
    void withoutTheRefundTheAppAsks() {
        AssetYear year =
                net("10000")
                        .document(
                                bill("bill", TestYear.PRIMARY, "false")
                                        .francs("amount_total", "1000")
                                        .build());
        assertReady(year, "health.302", "1000");
        for (String line : List.of("health.308", "health.318", "health.314")) {
            assertNone(year, line, "health_refund_missing");
        }
        for (String line : BOTH) {
            assertNone(year, line, "health_refund_missing");
        }
        assertReady(net("10000").document(bill("1000", "0").build()), STATE, "500");
    }

    @Test
    void aBillThatTheInsurerListsDoesNotCountTwice() {
        AssetYear year =
                net("10000")
                        .document(overview("1500").build())
                        .document(
                                bill("bill", TestYear.PRIMARY, "true")
                                        .francs("amount_total", "1000")
                                        .build());
        assertReady(year, "health.317", "1500");
        assertReady(year, STATE, "1000");
    }

    /** Without the word of a person, the insurer may list the bill already. */
    @Test
    void anUncheckedAnswerAboutTheOverviewNeedsACheck() {
        JobCase job =
                new JobCase(Who.ONE, TestYear.couple())
                        .paper(bill("1000", "0"))
                        .unchecked("in_insurer_overview");
        for (String line : List.of("health.302", "health.308", "health.317")) {
            assertEquals(
                    GuideFieldState.NEEDS_CHECK,
                    TestRules.guide(new Rules2026(), job.facts(), job.entries()).get(line).state(),
                    line);
        }
    }

    @Test
    void aRefundAboveTheBillIsAQuestion() {
        AssetYear year = net("10000").document(bill("1000", "1001").build());
        assertDoubt(year, "health.308", "health_refund_higher");
        assertDoubt(year, "health.314", "health_refund_higher");
        assertReady(net("10000").document(bill("1000", "1000").build()), STATE, "0");
    }

    @Test
    void anOverviewWithoutItsTotalIsAQuestion() {
        AssetYear year =
                net("10000")
                        .document(
                                new TestPaper("none", "health_costs_overview", TestYear.PRIMARY)
                                        .francs("not_covered", "900")
                                        .build());
        assertNone(year, "health.300", "answer_missing");
        assertNone(year, "health.317", "answer_missing");
    }

    @Test
    void twoPapersOfOneIssuerAreAQuestion() {
        TestPaper second =
                bill("other", TestYear.PRIMARY, "false")
                        .francs("amount_total", "1000")
                        .francs("amount_reimbursed", "0")
                        .issuer("TEST-bill-issuer");
        AssetYear year = net("10000").document(bill("1000", "0").build()).document(second.build());
        assertDoubt(year, "health.302", "paper_twice");
        assertEquals("2000", year.amountOf("health.302"));
        assertDoubt(year, "health.308", "paper_twice");
    }

    @ParameterizedTest
    @CsvSource({"2026-12-31, ''", "2025-12-31, health_other_year", "2027-01-01, health_other_year"})
    void aBillOfAnotherYearIsAQuestion(String date, String note) {
        AssetYear year =
                net("10000")
                        .document(
                                bill("1000", "0")
                                        .word("invoice_date", ValueType.DATE, date)
                                        .build());
        assertEquals(note, year.noteOf("health.302"));
        assertEquals(
                note.isEmpty() ? GuideFieldState.READY : GuideFieldState.NEEDS_CHECK,
                year.stateOf("health.302"));
    }

    @Test
    void anAmountInAnotherCurrencyIsNotCounted() {
        AssetYear year =
                net("10000")
                        .document(
                                bill("bill", TestYear.PRIMARY, "false")
                                        .money("amount_total", new Money(BigDecimal.ONE, "EUR"))
                                        .francs("amount_reimbursed", "0")
                                        .build());
        assertNone(year, "health.302", "income_amount_unusable");
        assertEquals("-", year.amountOf(STATE));
    }

    /** A supported person counts only with the deduction. */
    @Test
    void theCostsOfAnotherPersonNeedACheck() {
        AssetYear year =
                net("10000")
                        .person(TestYear.CHILD, "OTHER", 1970)
                        .document(
                                bill("bill", TestYear.CHILD, "false")
                                        .francs("amount_total", "1000")
                                        .francs("amount_reimbursed", "0")
                                        .build());
        assertNone(year, "health.302", "list_other_owner");
        assertNone(year, "health.308", "list_other_owner");
    }

    @Test
    void theCostsOfAYoungChildCount() {
        AssetYear year =
                net("10000")
                        .person(TestYear.CHILD, "CHILD", 2020)
                        .document(
                                bill("bill", TestYear.CHILD, "false")
                                        .francs("amount_total", "1000")
                                        .francs("amount_reimbursed", "0")
                                        .build());
        assertReady(year, STATE, "500");
    }

    @Test
    void withoutANetIncomeThereIsNoDeduction() {
        AssetYear year = AssetYear.couple().document(overview("1500").build());
        assertNone(year, "health.319.state", "net_income_missing");
        assertNone(year, STATE, "net_income_missing");
    }

    /** Diagnosis and treatment are never in a step: it has amounts and texts of the pack. */
    @Test
    void theStepsHoldOnlyAmounts() {
        AssetYear year = net("10000").document(bill("1500", "0").build());
        assertEquals(
                List.of("health_own_share", "round"),
                year.guide().get("health.319.state").steps().stream()
                        .map(Step::operation)
                        .toList());
        assertEquals(
                List.of("health_deduction"),
                year.guide().get("health.320.state").steps().stream()
                        .map(Step::operation)
                        .toList());
    }
}
