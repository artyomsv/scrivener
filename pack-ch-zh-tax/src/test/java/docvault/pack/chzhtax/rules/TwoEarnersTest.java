package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.AssetYear.assertDoubt;
import static docvault.pack.chzhtax.rules.AssetYear.assertReady;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Step;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-04: the rule C24, line 290 (docs/spec/07, section 11). */
@Covers({"FR-80", "FR-81"})
class TwoEarnersTest {

    private static final String STATE = "deductions.290.state";
    private static final String FEDERAL = "deductions.290.federal";
    private static final List<String> BOTH = List.of(STATE, FEDERAL);
    private static final String UNCLEAR = "two_earners_unclear";
    private static final BigDecimal COSTS = new BigDecimal("1000");

    /** Person 1 has 99000 left, and person 2 the given amount. Each has costs of 1000. */
    private static AssetYear rest(String left) {
        String salary = new BigDecimal(left).add(COSTS).toPlainString();
        return costs(costs(AssetYear.couple(), "_p1").amount("line_100", "100000"), "_p2")
                .amount("line_101", salary);
    }

    private static AssetYear costs(AssetYear year, String person) {
        return year.amount("job_costs_actual" + person, COSTS.toPlainString());
    }

    /** Only person 1 has a salary. */
    private static AssetYear oneSalary() {
        return costs(AssetYear.couple(), "_p1").amount("line_100", "100000");
    }

    private static List<String> operations(AssetYear year, String line) {
        return year.guide().get(line).steps().stream().map(Step::operation).toList();
    }

    /** 0, the maximum of the canton, the federal minimum, its double, and the federal maximum. */
    @ParameterizedTest
    @CsvSource({
        "0, 0, 0",
        "1, 1, 1",
        "6199, 6199, 6199",
        "6200, 6200, 6200",
        "6201, 6200, 6201",
        "8599, 6200, 8599",
        "8600, 6200, 8600",
        "8601, 6200, 8600",
        "17200, 6200, 8600",
        "17202, 6200, 8601",
        "28198, 6200, 14099",
        "28200, 6200, 14100",
        "28202, 6200, 14100"
    })
    void theLowerIncomeDecides(String left, String state, String federal) {
        assertReady(rest(left), STATE, state);
        assertReady(rest(left), FEDERAL, federal);
    }

    @Test
    void theLowerIncomeCanBeThatOfPerson1() {
        AssetYear year =
                costs(costs(AssetYear.couple(), "_p1").amount("line_100", "6000"), "_p2")
                        .amount("line_101", "100000");
        assertReady(year, STATE, "5000");
        assertReady(year, FEDERAL, "5000");
    }

    @Test
    void theStepsShowBothIncomes() {
        String first = "two_earners_income, two_earners_costs, two_earners_rest";
        assertEquals(
                List.of((first + ", " + first + ", two_earners_lower, min, round").split(", ")),
                operations(rest("7000"), STATE));
        assertEquals(
                "two_earners_share",
                operations(rest("7000"), FEDERAL).get(operations(rest("7000"), STATE).size() - 2));
    }

    @Test
    void onlyTheFederalLineNamesTheCircular() {
        assertEquals(
                List.of("ch-zh-tax.src.zh_guide_2026_part"),
                rest("7000").guide().get(STATE).sourceNeedIds());
        assertEquals(
                List.of("ch-zh-tax.src.zh_guide_2026_part", TwoEarners.CIRCULAR_30),
                rest("7000").guide().get(FEDERAL).sourceNeedIds());
    }

    @Test
    void aSinglePersonHasAnEmptyLine() {
        AssetYear single =
                costs(
                                new AssetYear()
                                        .person(TestYear.PRIMARY, "PRIMARY", 1970)
                                        .says("person1", TestYear.PRIMARY.toString()),
                                "_p1")
                        .amount("line_100", "100000");
        for (String line : BOTH) {
            assertEquals(GuideFieldState.EMPTY, single.stateOf(line), line);
        }
        single.amount("earned_income_other_p1", "5000");
        for (String line : BOTH) {
            assertEquals(GuideFieldState.EMPTY, single.stateOf(line), line);
            assertEquals("-", single.amountOf(line), line);
        }
    }

    @Test
    void aCoupleWithOneEarnerHasAnEmptyLine() {
        for (String line : BOTH) {
            assertEquals(GuideFieldState.EMPTY, oneSalary().stateOf(line), line);
        }
    }

    /** The guide, page 17, number 17, takes both off. */
    @Test
    void pensionPaymentsOfThePersonComeOff() {
        AssetYear third =
                rest("9000")
                        .says("pension_fund_p1", "YES")
                        .says("pension_fund_p2", "YES")
                        .paperOf(
                                Optional.of(TestYear.PARTNER),
                                "pillar3a_certificate",
                                "paid_ordinary=4000.00");
        AssetYear fund =
                rest("9000")
                        .paperOf(
                                Optional.of(TestYear.PARTNER),
                                "pension_fund_purchase",
                                "amount=4000.00");
        for (String line : BOTH) {
            assertReady(third, line, "5000");
            assertReady(fund, line, "5000");
        }
    }

    /** The purchase of person 1 leaves the lower income as it is. */
    @Test
    void aPaymentOfTheOtherPersonChangesNothing() {
        AssetYear year = rest("5000").paper("pension_fund_purchase", "amount=4000.00");
        for (String line : BOTH) {
            assertReady(year, line, "5000");
        }
    }

    /** No source says that a purchase into pillar 3a comes off. */
    @Test
    void aPurchaseIntoPillar3aIsAQuestionIfItChangesTheLine() {
        AssetYear changed = rest("9000").amount("line_264", "1000");
        assertReady(changed, STATE, "6200");
        assertDoubt(changed, FEDERAL, UNCLEAR);
        assertEquals("8600", changed.amountOf(FEDERAL));

        for (String line : BOTH) {
            assertReady(
                    rest("50000").amount("line_264", "1000"),
                    line,
                    line.equals(STATE) ? "6200" : "14100");
            assertDoubt(rest("5000").amount("line_264", "1"), line, UNCLEAR);
        }
    }

    /** Nobody knows whose purchase it is. */
    @Test
    void aPurchaseWithoutAPersonIsAQuestionIfItChangesTheLine() {
        AssetYear nobody =
                rest("5000").paperOf(Optional.empty(), "pension_fund_purchase", "amount=1.00");
        AssetYear typed = rest("5000").amount("line_280", "1");
        for (String line : BOTH) {
            assertDoubt(nobody, line, UNCLEAR);
            assertEquals("5000", nobody.amountOf(line), line);
            assertDoubt(typed, line, UNCLEAR);
        }
        assertReady(rest("50000").amount("line_280", "1"), FEDERAL, "14100");
    }

    /** Circular 30, number 9.2, counts them. The guide of the canton does not say it. */
    @Test
    void aDailyAllowanceCountsForTheFederalTax() {
        AssetYear year = rest("4000").amount("line_141", "5000");
        assertReady(year, FEDERAL, "8600");
        assertDoubt(year, STATE, UNCLEAR);
        assertEquals("4000", year.amountOf(STATE));

        AssetYear alone = oneSalary().amount("line_141", "5000");
        assertReady(alone, FEDERAL, "5000");
        assertDoubt(alone, STATE, UNCLEAR);
        assertEquals("-", alone.amountOf(STATE));
    }

    /** No source says if a family allowance is an earned income. */
    @Test
    void aFamilyAllowanceIsAQuestion() {
        AssetYear year =
                rest("4000")
                        .document(
                                new TestPaper("family", "family_allowance", TestYear.PARTNER)
                                        .francs("amount", "1000")
                                        .word("paid_directly", ValueType.YES_NO, "true")
                                        .build());
        for (String line : BOTH) {
            assertDoubt(year, line, UNCLEAR);
        }
    }

    @Test
    void workOfItsOwnIsAnEarnedIncome() {
        AssetYear year = oneSalary().amount("line_121", "30000");
        assertReady(year, STATE, "6200");
        assertReady(year, FEDERAL, "14100");
    }

    /** With work together, a part of this income can belong to the other person. */
    @Test
    void workOfItsOwnCanBeWorkTogether() {
        AssetYear low = oneSalary().amount("line_121", "5000");
        AssetYear alone = AssetYear.couple().amount("line_120", "50000");
        for (String line : BOTH) {
            assertDoubt(low, line, UNCLEAR);
            assertEquals("5000", low.amountOf(line), line);
            assertDoubt(alone, line, UNCLEAR);
            assertEquals("-", alone.amountOf(line), line);
        }
    }

    @Test
    void theOwnEntryIsAnEarnedIncome() {
        AssetYear year = oneSalary().amount("earned_income_other_p2", "30000");
        assertReady(year, STATE, "6200");
        assertReady(year, FEDERAL, "14100");
    }

    /** It can be the same money as the line of the work of its own. */
    @Test
    void theOwnEntryBesideWorkOfItsOwnIsAQuestion() {
        AssetYear year =
                oneSalary().amount("line_121", "10000").amount("earned_income_other_p2", "10000");
        assertReady(year, STATE, "6200");
        assertDoubt(year, FEDERAL, UNCLEAR);
        assertEquals("8600", year.amountOf(FEDERAL));
    }

    @ParameterizedTest
    @CsvSource({"1, EUR", "-1, CHF"})
    void anAmountThatIsNoneIsNotCounted(String amount, String currency) {
        AssetYear year = oneSalary().amount("earned_income_other_p2", amount, currency);
        for (String line : BOTH) {
            assertDoubt(year, line, "pension_amount_unusable");
            assertEquals("-", year.amountOf(line), line);
        }
    }

    /** The paper can be about work of its own. The note of the open line says why. */
    @Test
    void anOpenIncomeLeavesTheLineOpen() {
        AssetYear year = rest("7000").paper("unsupported_tax_paper");
        for (String line : BOTH) {
            assertDoubt(year, line, "topic_unclear");
            assertEquals("-", year.amountOf(line), line);
        }
    }
}
