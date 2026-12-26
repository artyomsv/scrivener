package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.JobCase.assertCheck;
import static docvault.pack.chzhtax.rules.JobCase.assertReady;
import static docvault.pack.chzhtax.rules.JobCase.francs;
import static docvault.pack.chzhtax.rules.OtherJobCostsTest.certificate;
import static docvault.pack.chzhtax.rules.OtherJobCostsTest.main;
import static docvault.pack.chzhtax.rules.OtherJobCostsTest.onlyOtherCosts;
import static docvault.pack.chzhtax.rules.OtherJobCostsTest.side;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-PAC-04: rule C10 for part-time work and for a part of a year. Source: federal order on job
 * costs (SR 642.118.1), art. 7, paragraph 2. It lowers the flat amount and has no number.
 */
@Covers({"FR-80", "FR-81"})
class PartTimeTest {

    private static final List<Column> COLUMNS = List.of(Column.STATE, Column.FEDERAL);
    private static final BigDecimal FLAT_AMOUNT = new BigDecimal("3000");

    private static final int FLAT = 12;
    private static final int ACTUAL = 13;
    private static final int SIDE_FLAT = 16;
    private static final int TOTAL = 20;

    /** A main job for the whole year, without an answer about part-time work. */
    private static JobCase notAnswered(Who who) {
        return onlyOtherCosts(
                JobCase.withoutCertificate(who)
                        .paper(certificate(who, "main", false, "100000", "2026-12-31")));
    }

    private static void assertOpen(JobCase job) {
        for (Column column : COLUMNS) {
            GuideField line = job.line(FLAT, column);
            assertCheck(OtherCostTexts.PART_TIME, line);
            assertEquals(francs(FLAT_AMOUNT), line.amount());
            assertEquals(GuideFieldState.NEEDS_CHECK, job.line(TOTAL, column).state());
        }
    }

    @ParameterizedTest
    @EnumSource(
            value = Who.class,
            names = {"ONE", "TWO"})
    void withNoTheLineIsReady(Who who) {
        JobCase job = notAnswered(who).says("part_time", "NO");
        for (Column column : COLUMNS) {
            assertReady(FLAT_AMOUNT, job.line(FLAT, column));
            assertEquals(Optional.empty(), job.line(FLAT, column).noteKey());
            assertReady(FLAT_AMOUNT, job.line(TOTAL, column));
        }
        assertEquals(
                List.of("ch-zh-tax.src.zh_guide_2026_part", "ch-zh-tax.src.ch_job_costs"),
                job.line(FLAT, Column.FEDERAL).sourceNeedIds());
        assertEquals(
                List.of("ch-zh-tax.src.zh_guide_2026_part"),
                job.line(FLAT, Column.STATE).sourceNeedIds());
    }

    @ParameterizedTest
    @ValueSource(strings = {"YES", "TEST-text", "no"})
    void eachOtherAnswerIsAQuestion(String answer) {
        assertOpen(notAnswered(Who.ONE).says("part_time", answer));
        assertOpen(notAnswered(Who.TWO).says("part_time", answer));
    }

    @Test
    void withoutAnAnswerItIsAQuestion() {
        assertOpen(notAnswered(Who.ONE));
        assertOpen(notAnswered(Who.TWO));
    }

    @Test
    void theAnswerOfTheOtherPersonDoesNotCount() {
        TestYear first = TestYear.couple().says("part_time_p2", "NO");
        assertOpen(
                onlyOtherCosts(
                        new JobCase(Who.ONE, first)
                                .paper(
                                        certificate(
                                                Who.ONE, "main", false, "100000", "2026-12-31"))));

        TestYear second = TestYear.couple().says("part_time_p1", "NO");
        assertOpen(
                onlyOtherCosts(
                        new JobCase(Who.TWO, second)
                                .paper(
                                        certificate(
                                                Who.TWO, "main", false, "100000", "2026-12-31"))));

        TestYear yes = TestYear.couple().says("part_time_p2", "YES").says("part_time_p1", "NO");
        JobCase job =
                new JobCase(Who.ONE, yes)
                        .paper(certificate(Who.ONE, "main", false, "100000", "2026-12-31"));
        assertReady(FLAT_AMOUNT, job.line(FLAT, Column.FEDERAL));
    }

    /** Nobody gets a question without need. */
    @Test
    void theActualCostsAndASideJobNeedNoAnswer() {
        JobCase actual = notAnswered(Who.ONE).amount("job_costs_actual", new BigDecimal("2500"));
        JobCase side = onlyOtherCosts(side("10000"));
        for (Column column : COLUMNS) {
            assertEquals(GuideFieldState.EMPTY, actual.line(FLAT, column).state());
            assertReady(new BigDecimal("2500"), actual.line(ACTUAL, column));
            assertReady(new BigDecimal("2500"), actual.line(TOTAL, column));
            assertEquals(GuideFieldState.EMPTY, side.line(FLAT, column).state());
            assertReady(new BigDecimal("2000"), side.line(SIDE_FLAT, column));
            assertReady(new BigDecimal("2000"), side.line(TOTAL, column));
        }
    }

    /** An answer alone is no job. */
    @Test
    void anAnswerWithoutAJobGivesNothing() {
        JobCase job = JobCase.withoutCertificate(Who.ONE).says("part_time", "YES");

        assertEquals(GuideFieldState.EMPTY, job.line(FLAT, Column.FEDERAL).state());
    }

    /** The federal order lowers the flat amount without a number. That of the canton is silent. */
    @Test
    void aPartOfAYearIsNeverReady() {
        assertOpen(
                onlyOtherCosts(
                        JobCase.withoutCertificate(Who.ONE)
                                .paper(certificate(Who.ONE, "half", false, "100000", "2026-06-30"))
                                .says("part_time", "NO")));

        for (String field : List.of("period_from", "period_to")) {
            assertOpen(onlyOtherCosts(main(Who.ONE, "100000").missing(field)));
            assertOpen(onlyOtherCosts(main(Who.ONE, "100000").unchecked(field)));
        }
    }
}
