package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.JobCase.assertCheck;
import static docvault.pack.chzhtax.rules.JobCase.assertNoAmount;
import static docvault.pack.chzhtax.rules.OtherJobCostsTest.main;
import static docvault.pack.chzhtax.rules.OtherJobCostsTest.onlyOtherCosts;
import static docvault.pack.chzhtax.rules.OtherJobCostsTest.side;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-PAC-04: the rules C10 to C12 with an own entry that takes the flat amount away and gives no
 * costs. The deduction must not be away in silence.
 */
@Covers({"FR-80", "FR-81"})
class OtherCostEntriesTest {

    private static final List<Column> COLUMNS = List.of(Column.STATE, Column.FEDERAL);

    private static final int FLAT = 12;
    private static final int ACTUAL = 13;
    private static final int SIDE_FLAT = 16;
    private static final int SIDE_ACTUAL = 17;
    private static final int TOTAL = 20;

    /** Then nobody knows which of the two the user wants. */
    @Test
    void anUnreadableEntryGivesNoAmount() {
        JobCase main =
                onlyOtherCosts(main(Who.ONE, "100000")).says("job_costs_actual", "TEST-text");
        JobCase side = onlyOtherCosts(side("10000")).says("side_job_costs_actual", "TEST-text");
        for (Column column : COLUMNS) {
            assertEquals(Optional.empty(), main.line(FLAT, column).amount());
            assertNoAmount(GuideNotes.ANSWER_MISSING, main.line(ACTUAL, column));
            assertNoAmount(GuideNotes.ANSWER_MISSING, main.line(TOTAL, column));
            assertEquals(Optional.empty(), side.line(SIDE_FLAT, column).amount());
            assertNoAmount(GuideNotes.ANSWER_MISSING, side.line(SIDE_ACTUAL, column));
            assertNoAmount(GuideNotes.ANSWER_MISSING, side.line(TOTAL, column));
        }
    }

    /** Else the whole deduction would be away in silence. 0.49 is 0 on the form. */
    @ParameterizedTest
    @CsvSource({"0.00", "0.49"})
    void anEntryOfZeroIsAQuestion(String cost) {
        JobCase main =
                onlyOtherCosts(main(Who.ONE, "100000"))
                        .amount("job_costs_actual", new BigDecimal(cost));
        JobCase side =
                onlyOtherCosts(side("10000")).amount("side_job_costs_actual", new BigDecimal(cost));
        for (Column column : COLUMNS) {
            assertCheck(OtherCostTexts.NO_COSTS, main.line(ACTUAL, column));
            assertCheck(OtherCostTexts.NO_COSTS, side.line(SIDE_ACTUAL, column));
            assertEquals(GuideFieldState.NEEDS_CHECK, main.line(TOTAL, column).state());
            assertEquals(GuideFieldState.NEEDS_CHECK, side.line(TOTAL, column).state());
        }
    }

    /** One adult, but the costs are of person 2. Or person 1 is no adult of the return. */
    @Test
    void anEntryOfNobodyInTheReturnIsAQuestion() {
        for (String entry : List.of("job_costs_actual", "side_job_costs_actual")) {
            int line = entry.startsWith("side") ? SIDE_ACTUAL : ACTUAL;
            JobCase second =
                    onlyOtherCosts(new JobCase(Who.TWO, TestYear.single()))
                            .amount(entry, new BigDecimal("900"));
            assertCheck(OtherCostTexts.ABOVE_SALARY, second.line(line, Column.STATE));
            assertEquals(GuideFieldState.NEEDS_CHECK, second.line(TOTAL, Column.STATE).state());

            TestYear year = TestYear.couple().says("person1", TestYear.CHILD.toString());
            JobCase unknown =
                    onlyOtherCosts(new JobCase(Who.ONE, year)).amount(entry, new BigDecimal("900"));
            assertCheck(GuideNotes.ANSWER_MISSING, unknown.line(line, Column.STATE));
            assertCheck(GuideNotes.ANSWER_MISSING, unknown.line(TOTAL, Column.STATE));
        }
    }

    /** Without the salary there is no flat amount, and the sum waits for it. */
    @Test
    void anOpenSalaryLeavesNoSum() {
        JobCase job =
                onlyOtherCosts(main(Who.ONE, "100000"))
                        .says("travel_kind", "BICYCLE")
                        .missing("net_salary");

        assertNoAmount(GuideNotes.ANSWER_MISSING, job.line(FLAT, Column.STATE));
        assertNoAmount(GuideNotes.ANSWER_MISSING, job.line(TOTAL, Column.STATE));
    }

    /** An own amount for line 100 has no certificate, so nobody knows the part of the year. */
    @Test
    void withoutACertificateTheYearIsNotWhole() {
        YearFacts none = TestYear.couple().facts();

        assertFalse(JobFacts.of(Who.ONE, none, List.of()).isWholeYear());
    }
}
