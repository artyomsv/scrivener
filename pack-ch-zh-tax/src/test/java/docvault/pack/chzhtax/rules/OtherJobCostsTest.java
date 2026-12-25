package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.JobCase.assertCheck;
import static docvault.pack.chzhtax.rules.JobCase.assertNoAmount;
import static docvault.pack.chzhtax.rules.JobCase.assertReady;
import static docvault.pack.chzhtax.rules.JobCase.francs;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Step;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * T-PAC-04: the rules C10 to C12, the other costs of a job, the side job and the sum. Source: guide
 * of the canton for 2026, page 13, number 3 and 5, and form 360, number 3, 5 and 6. For a part of a
 * year: federal order on job costs (SR 642.118.1), art. 7, paragraph 2.
 */
@Covers({"FR-80", "FR-81"})
class OtherJobCostsTest {

    private static final List<Column> COLUMNS = List.of(Column.STATE, Column.FEDERAL);

    private static final int FLAT = 12;
    private static final int ACTUAL = 13;
    private static final int SIDE_FLAT = 16;
    private static final int SIDE_ACTUAL = 17;
    private static final int TOTAL = 20;

    private static TestPaper certificate(Who who, String name, boolean sideJob, String salary) {
        return certificate(who, name, sideJob, salary, "2026-12-31");
    }

    private static TestPaper certificate(
            Who who, String name, boolean sideJob, String salary, String end) {
        return new TestPaper(
                        name,
                        "salary_certificate",
                        who == Who.TWO ? TestYear.PARTNER : TestYear.PRIMARY)
                .francs("net_salary", salary)
                .word("side_job", ValueType.YES_NO, String.valueOf(sideJob))
                .word("free_transport", ValueType.YES_NO, "false")
                .word("canteen", ValueType.YES_NO, "false")
                .word("period_from", ValueType.DATE, "2026-01-01")
                .word("period_to", ValueType.DATE, end);
    }

    private static JobCase main(Who who, String salary) {
        return JobCase.withoutCertificate(who).paper(certificate(who, "main", false, salary));
    }

    private static JobCase side(String salary) {
        return JobCase.withoutCertificate(Who.ONE)
                .paper(certificate(Who.ONE, "side", true, salary));
    }

    /** No travel, no meals and no shift work. So the sum has only the other costs. */
    private static JobCase onlyOtherCosts(JobCase job) {
        return job.says("travel_kind", "NONE").says("meal_days", "0").says("shift_days", "0");
    }

    private static BigDecimal number(String text) {
        return new BigDecimal(text);
    }

    /** 3% of 66683 is 2000.49, of 66684 is 2000.52, of 133316 is 3999.48, of 133317 is 3999.51. */
    @ParameterizedTest
    @CsvSource({
        "2000, 2000",
        "66683, 2000",
        "66684, 2001",
        "100000, 3000",
        "133316, 3999",
        "133317, 4000",
        "200000, 4000"
    })
    void theFlatAmountIsBetweenItsLimits(String salary, String amount) {
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            for (Column column : COLUMNS) {
                assertReady(number(amount), main(who, salary).line(FLAT, column));
            }
        }
    }

    /** 20% of 4002 is 800.40, of 4003 is 800.60, of 11997 is 2399.40, of 11998 is 2399.60. */
    @ParameterizedTest
    @CsvSource({
        "800, 800",
        "4002, 800",
        "4003, 801",
        "10000, 2000",
        "11997, 2399",
        "11998, 2400",
        "20000, 2400"
    })
    void theFlatAmountOfASideJobIsBetweenItsLimits(String income, String amount) {
        for (Column column : COLUMNS) {
            assertReady(number(amount), side(income).line(SIDE_FLAT, column));
        }
    }

    @Test
    void aSalaryBelowTheLeastAmountIsAQuestion() {
        for (Column column : COLUMNS) {
            GuideField main = main(Who.ONE, "1999").line(FLAT, column);
            assertCheck(OtherCostTexts.ABOVE_SALARY, main);
            assertEquals(francs(number("2000")), main.amount());
            assertCheck(OtherCostTexts.ABOVE_SALARY, side("799").line(SIDE_FLAT, column));
        }
    }

    @Test
    void oneKindOfJobGivesNothingForTheOther() {
        assertEquals(
                GuideFieldState.EMPTY,
                main(Who.ONE, "100000").line(SIDE_FLAT, Column.STATE).state());
        assertEquals(GuideFieldState.EMPTY, side("10000").line(FLAT, Column.STATE).state());
    }

    /** The federal order lowers the flat amount without a number. That of the canton is silent. */
    @ParameterizedTest
    @EnumSource(
            value = Column.class,
            names = {"STATE", "FEDERAL"})
    void aPartOfAYearIsNeverReady(Column column) {
        JobCase half =
                JobCase.withoutCertificate(Who.ONE)
                        .paper(certificate(Who.ONE, "half", false, "100000", "2026-06-30"));

        assertCheck(OtherCostTexts.PART_TIME, half.line(FLAT, column));
        assertEquals(GuideFieldState.NEEDS_CHECK, onlyOtherCosts(half).line(TOTAL, column).state());

        for (String field : List.of("period_from", "period_to")) {
            JobCase unknown = main(Who.ONE, "100000").missing(field);
            assertCheck(OtherCostTexts.PART_TIME, unknown.line(FLAT, column));
            JobCase unchecked = main(Who.ONE, "100000").unchecked(field);
            assertCheck(OtherCostTexts.PART_TIME, unchecked.line(FLAT, column));
        }
    }

    /** No paper says it, so the note stands at each flat amount of a main job. */
    @Test
    void theNoteAboutPartTimeWorkIsAlwaysThere() {
        GuideField line = main(Who.ONE, "100000").line(FLAT, Column.FEDERAL);

        assertEquals(GuideFieldState.READY, line.state());
        assertEquals(Optional.of(OtherCostTexts.PART_TIME), line.noteKey());
        assertEquals(
                List.of("ch-zh-tax.src.zh_guide_2026_part", "ch-zh-tax.src.ch_job_costs"),
                line.sourceNeedIds());

        GuideField state = main(Who.ONE, "100000").line(FLAT, Column.STATE);
        assertEquals(Optional.of(OtherCostTexts.PART_TIME), state.noteKey());
        assertEquals(List.of("ch-zh-tax.src.zh_guide_2026_part"), state.sourceNeedIds());
        assertEquals(Optional.empty(), side("10000").line(SIDE_FLAT, Column.STATE).noteKey());
    }

    /** The own entry decides, also if it is the lower amount. The steps show both. */
    @ParameterizedTest
    @CsvSource({"2500", "3500"})
    void theActualCostsTakeThePlaceOfTheFlatAmount(String cost) {
        JobCase job = main(Who.TWO, "100000").amount("job_costs_actual", number(cost));
        for (Column column : COLUMNS) {
            GuideField line = job.line(ACTUAL, column);

            assertReady(number(cost), line);
            assertEquals(Optional.of(OtherCostTexts.PROOF), line.noteKey());
            assertEquals(
                    List.of("job_costs_share", "job_costs_flat", "job_costs_actual", "round"),
                    line.steps().stream().map(Step::operation).toList());
            assertEquals(0, line.steps().get(1).result().amount().compareTo(number("3000")));
            assertEquals(GuideFieldState.EMPTY, job.line(FLAT, column).state());
            assertReady(number(cost), onlyOtherCosts(job).line(TOTAL, column));
        }
    }

    @Test
    void theActualCostsOfASideJobAreForItsOwnLine() {
        JobCase job = side("10000").amount("side_job_costs_actual", number("900"));

        assertReady(number("900"), job.line(SIDE_ACTUAL, Column.STATE));
        assertEquals(GuideFieldState.EMPTY, job.line(SIDE_FLAT, Column.STATE).state());
        assertEquals(GuideFieldState.EMPTY, job.line(ACTUAL, Column.STATE).state());
    }

    @Test
    void costsAboveTheSalaryOrWithoutASalaryAreAQuestion() {
        JobCase above = main(Who.ONE, "3000").amount("job_costs_actual", number("3001"));
        assertCheck(OtherCostTexts.ABOVE_SALARY, above.line(ACTUAL, Column.STATE));

        JobCase without =
                JobCase.withoutCertificate(Who.ONE).amount("job_costs_actual", number("0.01"));
        assertCheck(OtherCostTexts.ABOVE_SALARY, without.line(ACTUAL, Column.STATE));
    }

    @Test
    void costsBelowZeroAreNotCounted() {
        JobCase job =
                onlyOtherCosts(main(Who.ONE, "100000")).amount("job_costs_actual", number("-0.01"));

        assertNoAmount(PensionTexts.AMOUNT_UNUSABLE, job.line(ACTUAL, Column.STATE));
        assertNoAmount(PensionTexts.AMOUNT_UNUSABLE, job.line(TOTAL, Column.STATE));
    }

    /** Then nobody knows which of the two the user wants. */
    @Test
    void anUnreadableEntryGivesNoAmount() {
        JobCase job = onlyOtherCosts(main(Who.ONE, "100000")).says("job_costs_actual", "TEST-text");

        assertEquals(Optional.empty(), job.line(FLAT, Column.STATE).amount());
        assertNoAmount(GuideNotes.ANSWER_MISSING, job.line(ACTUAL, Column.STATE));
        assertNoAmount(GuideNotes.ANSWER_MISSING, job.line(TOTAL, Column.STATE));
    }

    /** 700 for the bicycle, 15 for a meal, 15 for a shift, 3000 and 2000. */
    @Test
    void theSumHasEachCostOfTheColumn() {
        JobCase job =
                main(Who.ONE, "100000")
                        .paper(certificate(Who.ONE, "side", true, "10000"))
                        .says("travel_kind", "BICYCLE")
                        .says("meal_days", "1")
                        .says("shift_days", "1");
        for (Column column : COLUMNS) {
            GuideField line = job.line(TOTAL, column);
            assertReady(number("5730"), line);
            assertEquals(5, line.steps().getFirst().operands().size());
        }
    }

    /** Line 2860 has no rule, but an own amount in it counts. */
    @ParameterizedTest
    @EnumSource(
            value = Who.class,
            names = {"ONE", "TWO"})
    void anOwnAmountForTheWeeklyStayIsInTheSum(Who who) {
        String entry = "line_" + who.code(2860, 1);
        JobCase job =
                onlyOtherCosts(
                        new JobCase(who, TestYear.couple().amount(entry))
                                .paper(certificate(who, "main", false, "100000")));

        assertEquals(2, job.line(TOTAL, Column.STATE).steps().getFirst().operands().size());
    }

    @Test
    void anOpenPartLeavesNoSum() {
        JobCase job = main(Who.ONE, "100000").says("travel_kind", "NONE").says("shift_days", "0");

        assertNoAmount(GuideNotes.ANSWER_MISSING, job.line(TOTAL, Column.STATE));
    }

    /** An own amount for line 213 does not take the flat amount away, so both would count. */
    @ParameterizedTest
    @CsvSource({"line_213, false, 100000", "line_217, true, 10000"})
    void theFlatAmountAndTheActualCostsTogetherAreAQuestion(
            String entry, boolean sideJob, String salary) {
        JobCase job =
                onlyOtherCosts(
                        new JobCase(Who.ONE, TestYear.couple().amount(entry))
                                .paper(certificate(Who.ONE, "job", sideJob, salary)));

        assertCheck(OtherCostTexts.FLAT_AND_ACTUAL, job.line(TOTAL, Column.STATE));
    }

    /** Rule C01 asks for two main jobs. The lines that use the salary then ask too. */
    @Test
    void twoMainJobsStayAQuestion() {
        JobCase job =
                onlyOtherCosts(main(Who.ONE, "50000"))
                        .paper(certificate(Who.ONE, "second", false, "50000"));

        assertEquals(GuideFieldState.NEEDS_CHECK, job.line(FLAT, Column.STATE).state());
        assertEquals(GuideFieldState.NEEDS_CHECK, job.line(TOTAL, Column.STATE).state());

        job.amount("job_costs_actual", number("2500"));
        GuideField total = job.line(TOTAL, Column.STATE);
        assertEquals(GuideFieldState.NEEDS_CHECK, total.state());
        assertEquals(francs(number("2500")), total.amount());
    }

    @Test
    void theSumGoesToTheTaxReturn() {
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            JobCase job = onlyOtherCosts(main(who, "100000"));
            GuideField line =
                    TestRules.guide(
                                    new JobCase.RealRules(Status.CONFIRMED),
                                    job.facts(),
                                    job.entries())
                            .get("deductions." + who.code(220, 20) + ".federal");

            assertReady(number("3000"), line);
        }
    }

    @Test
    void theConstantsOf2026ArePreliminary() {
        GuideField line = main(Who.ONE, "100000").line(new Rules2026(), FLAT, Column.STATE);

        assertEquals(GuideFieldState.NEEDS_CHECK, line.state());
    }
}
