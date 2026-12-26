package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.JobCase.assertCheck;
import static docvault.pack.chzhtax.rules.JobCase.assertReady;
import static docvault.pack.chzhtax.rules.JobCase.by;
import static docvault.pack.chzhtax.rules.JobCase.francs;
import static docvault.pack.chzhtax.rules.JobCase.vehicle;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * T-PAC-04: rule C07, travel to work. Source: guide of the canton for 2026, page 12, number 1, and
 * form 360, number 1.
 */
@Covers({"FR-52", "FR-80", "FR-81"})
class TravelCostsTest {

    private static final List<Column> COLUMNS = List.of(Column.STATE, Column.FEDERAL);
    private static final String TICKET = "travel_ticket_cost";

    /** Each step around the limit of a column. The form has whole francs, rounded half up. */
    @ParameterizedTest
    @CsvSource({
        "-1.00, -1, -1",
        "-0.51, -1, -1",
        "-0.50, 0, 0",
        "-0.01, 0, 0",
        "0.00, 0, 0",
        "0.01, 0, 0",
        "0.50, 1, 0",
        "1.00, 1, 0"
    })
    void theLimitOfEachColumnCountsAtItsEdge(BigDecimal more, BigDecimal ticket, BigDecimal total) {
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            for (Column column : COLUMNS) {
                BigDecimal limit = limit(column);
                JobCase job = by(who, "PUBLIC").amount(TICKET, limit.add(more));

                assertReady(limit.add(ticket), job.line(1, column));
                assertReady(limit.add(total), job.line(5, column));
                assertEquals(
                        francs(limit.add(more)),
                        Optional.of(job.line(1, column).steps().getFirst().result()));
            }
        }
    }

    @Test
    void stateAndFederalTaxHaveOtherLimits() {
        JobCase job = by(Who.ONE, "PUBLIC").amount(TICKET, new BigDecimal("5200.00"));

        assertReady(new BigDecimal("5200"), job.line(5, Column.STATE));
        assertReady(new BigDecimal("3300"), job.line(5, Column.FEDERAL));
    }

    @ParameterizedTest
    @CsvSource({"0.00, 0", "0.01, 0", "0.49, 0", "0.50, 1"})
    void aSmallTicketIsRounded(BigDecimal cost, BigDecimal line) {
        assertReady(line, by(Who.ONE, "PUBLIC").amount(TICKET, cost).line(1, Column.STATE));
    }

    @ParameterizedTest
    @EnumSource(names = {"ONE", "TWO"})
    void aBicycleHasAFlatAmount(Who who) {
        for (Column column : COLUMNS) {
            JobCase job = by(who, "BICYCLE");
            assertReady(new BigDecimal("700"), job.line(2, column));
            assertReady(new BigDecimal("700"), job.line(5, column));
            assertEquals(GuideFieldState.EMPTY, job.line(1, column).state());
            assertEquals(GuideFieldState.EMPTY, job.line(4, column).state());
        }
    }

    /** Four kilometres: 4 x 0.75 = 3.00 for a car and 4 x 0.40 = 1.60 for a motorcycle. */
    @ParameterizedTest
    @CsvSource({"CAR, 1, 4, 3", "MOTORCYCLE, 1, 4, 2", "CAR, 2, 0.5, 1", "CAR, 1, 0, 0"})
    void aMotorVehicleHasARatePerKilometre(
            String kind, String days, String km, BigDecimal expected) {
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            GuideField line = vehicle(who, kind, days, km).line(4, Column.FEDERAL);
            assertReady(expected, line);
            assertEquals(
                    List.of("ch-zh-tax.src.zh_form_360_2026", "ch-zh-tax.src.zh_guide_2026_part"),
                    line.sourceNeedIds());
        }
    }

    @ParameterizedTest
    @CsvSource({
        "CAR, travel_car_km, FEDERAL, 4",
        "MOTORCYCLE, travel_motorcycle_km, FEDERAL, 5",
        "MOTORCYCLE, travel_motorcycle_km, STATE, 5"
    })
    void theLimitCountsForAMotorVehicleToo(
            String kind, String rate, Column column, BigDecimal step) {
        BigDecimal limit = limit(column);
        BigDecimal km = limit.divide(JobCase.constant(rate), 0, RoundingMode.UNNECESSARY);
        BigDecimal cost = step.multiply(JobCase.constant(rate));

        for (Who who : List.of(Who.ONE, Who.TWO)) {
            JobCase below = vehicle(who, kind, "1", km.subtract(step).toPlainString());
            assertReady(limit.subtract(cost), below.line(5, column));
            JobCase above = vehicle(who, kind, "1", km.add(step).toPlainString());
            assertReady(limit.add(cost), above.line(4, column));
            assertReady(limit, above.line(5, column));
        }
    }

    @ParameterizedTest
    @CsvSource({"PUBLIC, 1", "BICYCLE, 2", "CAR, 4", "MOTORCYCLE, 4"})
    void aCrossInBoxFGivesZeroWithANote(String kind, int line) {
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            JobCase job =
                    JobCase.withoutCertificate(who)
                            .certificate(Map.of("free_transport", "true"))
                            .says("travel_kind", kind);
            for (Column column : COLUMNS) {
                for (int code : List.of(line, 5)) {
                    assertEquals(
                            Optional.of(GuideNotes.TRAVEL_FREE), job.line(code, column).noteKey());
                    assertReady(BigDecimal.ZERO, job.line(code, column));
                }
            }
        }
    }

    /**
     * Guide, page 12, number 1: who has a company car cannot deduct travel costs. So the amount is
     * known, also without the way of travel. The line still waits for the answer.
     */
    @Test
    void aCrossInBoxFSaysMoreThanThatAnAnswerIsMissing() {
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            JobCase job =
                    JobCase.withoutCertificate(who).certificate(Map.of("free_transport", "true"));
            for (Column column : COLUMNS) {
                assertCheck(GuideNotes.TRAVEL_FREE, job.line(5, column));
                assertEquals(francs(BigDecimal.ZERO), job.line(5, column).amount());
                assertCheck(GuideNotes.ANSWER_MISSING, JobCase.of(who).line(5, column));
            }
        }
    }

    /** Guide, page 13, number 5: the flat amount of the side job has its travel costs in it. */
    @Test
    void theBoxOfASideJobDoesNotCount() {
        JobCase job =
                by(Who.ONE, "BICYCLE")
                        .certificate(Map.of("side_job", "true", "free_transport", "true"));

        assertReady(new BigDecimal("700"), job.line(5, Column.STATE));
    }

    @Test
    void theCostsOfTheTicketsAreAddedUp() {
        JobCase job =
                by(Who.TWO, "PUBLIC")
                        .pass("a", new BigDecimal("0.49"), "CHF")
                        .pass("b", new BigDecimal("0.01"), "CHF");
        assertReady(BigDecimal.ONE, job.line(1, Column.STATE));

        assertEquals(
                GuideFieldState.NEEDS_CHECK, job.unchecked("amount").line(1, Column.STATE).state());
    }

    /** No way to work is no cost, and an empty line is not 0. */
    @Test
    void withoutAWayToWorkTheLinesAreEmpty() {
        for (int line : List.of(1, 2, 4, 5)) {
            GuideField field = by(Who.ONE, "NONE").line(line, Column.STATE);
            assertEquals(GuideFieldState.EMPTY, field.state());
            assertEquals(Optional.empty(), field.amount());
        }
    }

    @Test
    void theOwnAmountOfALineIsInTheSum() {
        TestYear year = TestYear.couple().amount("line_204");
        GuideField total =
                new JobCase(Who.ONE, year)
                        .certificate(Map.of())
                        .says("travel_kind", "BICYCLE")
                        .line(5, Column.STATE);

        assertReady(new BigDecimal("700"), total);
        assertEquals(
                francs(new BigDecimal("700.01")), Optional.of(total.steps().getFirst().result()));
    }

    /** The constants of 2026 are preliminary until the guide for the full year is read. */
    @Test
    void theRealRulesGiveAtMostNeedsCheck() {
        for (int line : List.of(2, 5)) {
            GuideField field = by(Who.ONE, "BICYCLE").line(new Rules2026(), line, Column.STATE);
            assertEquals(GuideFieldState.NEEDS_CHECK, field.state());
            assertEquals(francs(new BigDecimal("700")), field.amount());
        }
    }

    @Test
    void theOrderOfTheFactsDoesNotMatter() {
        JobCase job =
                by(Who.ONE, "PUBLIC")
                        .certificate(Map.of("free_transport", "true"))
                        .pass("a", new BigDecimal("0.01"), "CHF")
                        .pass("b", new BigDecimal("0.02"), "CHF")
                        .says("meal_days", "1")
                        .says("shift_days", "1");
        YearFacts facts = job.facts();
        YearFacts reversed =
                new YearFacts(
                        facts.year(), facts.persons().reversed(), facts.documents().reversed());

        assertNotEquals(facts, reversed);
        assertEquals(
                RuleSets.guide(facts, job.entries()),
                RuleSets.guide(reversed, job.entries().reversed()));
    }

    private static BigDecimal limit(Column column) {
        return JobCase.constant(
                column == Column.STATE ? "travel_limit.state" : "travel_limit.federal");
    }
}
