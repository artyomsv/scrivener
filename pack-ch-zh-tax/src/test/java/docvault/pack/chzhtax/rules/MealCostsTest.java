package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Money;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-PAC-04: the rules C08 and C09, meals and shift work. Source: guide of the canton for 2026, page
 * 12, number 2, and form 360, number 2. A whole number of days never gives the limit less 0.01, so
 * the tests use the last day below each limit and the first one above it.
 */
@Covers({"FR-52", "FR-80", "FR-81"})
class MealCostsTest {

    private static final List<Column> COLUMNS = List.of(Column.STATE, Column.FEDERAL);
    private static final int REDUCED = 6;
    private static final int FULL = 8;
    private static final int SHIFT = 10;

    /** 213 x 15 = 3195 and 214 x 15 = 3210. */
    @ParameterizedTest
    @CsvSource({"1, 15", "213, 3195", "214, 3200", "240, 3200"})
    void theFullRateHasItsLimit(String days, String amount) {
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            for (Column column : COLUMNS) {
                JobCase job = JobCase.of(who).says("meal_days", days);
                assertReady(amount, job.line(FULL, column));
                assertEmpty(job.line(REDUCED, column));
            }
        }
    }

    /** 1 x 7.50 = 7.50, 213 x 7.50 = 1597.50 and 214 x 7.50 = 1605. */
    @ParameterizedTest
    @CsvSource({"1, 8", "2, 15", "213, 1598", "214, 1600", "240, 1600"})
    void aCrossInBoxGGivesTheReducedRate(String days, String amount) {
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            for (Column column : COLUMNS) {
                JobCase job = canteen(who).says("meal_days", days);
                assertReady(amount, job.line(REDUCED, column));
                assertEmpty(job.line(FULL, column));
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"1, 15", "213, 3195", "214, 3200", "240, 3200"})
    void shiftWorkHasItsLimit(String days, String amount) {
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            for (Column column : COLUMNS) {
                assertReady(amount, JobCase.of(who).says("shift_days", days).line(SHIFT, column));
            }
        }
    }

    @Test
    void noDayGivesAnEmptyLine() {
        JobCase job = JobCase.of(Who.ONE).says("meal_days", "0").says("shift_days", "0");
        for (int line : List.of(REDUCED, FULL, SHIFT)) {
            assertEmpty(job.line(line, Column.STATE));
        }
    }

    @Test
    void aMissingOrUnreadableNumberOfDaysIsNeverReady() {
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            for (int line : List.of(REDUCED, FULL)) {
                assertCheck(GuideNotes.ANSWER_MISSING, JobCase.of(who).line(line, Column.FEDERAL));
            }
            JobCase job = JobCase.of(who).says("meal_days", "TEST").says("shift_days", "TEST");
            for (int line : List.of(REDUCED, FULL, SHIFT)) {
                assertCheck(GuideNotes.ANSWER_MISSING, job.line(line, Column.STATE));
            }
        }
    }

    /** With another box G the same days give another amount in another line. */
    @ParameterizedTest
    @MethodSource("unclearCertificates")
    void anUnclearCertificateIsNeverReady(String name, UnaryOperator<JobCase> change) {
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            JobCase job = change.apply(JobCase.withoutCertificate(who)).says("meal_days", "1");
            for (Column column : COLUMNS) {
                for (int line : List.of(REDUCED, FULL)) {
                    assertEquals(GuideFieldState.NEEDS_CHECK, job.line(line, column).state(), name);
                }
            }
        }
    }

    static Stream<Arguments> unclearCertificates() {
        Map<String, String> crossed = Map.of("canteen", "true");
        return Stream.of(
                unclear("none", job -> job),
                unclear("no G", job -> job.certificate(Map.of()).missing("canteen")),
                unclear("G open", job -> job.certificate(Map.of()).unchecked("canteen")),
                unclear("cross open", job -> job.certificate(crossed).unchecked("canteen")),
                unclear("two", job -> job.certificate(Map.of()).certificate(crossed)),
                unclear("no job", job -> job.certificate(Map.of()).missing("side_job")),
                unclear("job open", job -> job.certificate(Map.of()).unchecked("side_job")),
                unclear("side job", job -> job.certificate(Map.of("side_job", "true"))));
    }

    private static Arguments unclear(String name, UnaryOperator<JobCase> change) {
        return Arguments.of(name, change);
    }

    /** Nobody can say for which days the canteen was there. */
    @Test
    void twoCertificatesThatDifferGiveNoAmount() {
        JobCase job = canteen(Who.ONE).certificate(Map.of()).says("meal_days", "1");
        for (int line : List.of(REDUCED, FULL)) {
            assertCheck(GuideNotes.CERTIFICATE_UNCLEAR, job.line(line, Column.STATE));
            assertEquals(Optional.empty(), job.line(line, Column.STATE).amount());
        }
    }

    @Test
    void shiftWorkNeedsAMainJob() {
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            for (JobCase job :
                    List.of(
                            JobCase.withoutCertificate(who),
                            JobCase.of(who).unchecked("side_job"),
                            JobCase.of(who).missing("side_job"),
                            new JobCase(who, TestYear.couple().without("person1"))
                                    .certificate(Map.of()))) {
                assertEquals(
                        GuideFieldState.NEEDS_CHECK,
                        job.says("shift_days", "1").line(SHIFT, Column.STATE).state());
            }
        }
        // A single person has no person 2.
        JobCase nobody = new JobCase(Who.TWO, TestYear.single()).certificate(Map.of());
        assertCheck(
                GuideNotes.CERTIFICATE_UNCLEAR,
                nobody.says("shift_days", "1").line(SHIFT, Column.STATE));
    }

    /** (100 + 113) x 15 = 3195 and (100 + 114) x 15 = 3210, more than the 3200 of one year. */
    @Test
    void mealsAndShiftWorkTogetherStayBelowTheLimitOfOneYear() {
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            JobCase below = JobCase.of(who).says("meal_days", "100").says("shift_days", "113");
            assertReady("1500", below.line(FULL, Column.STATE));
            assertReady("1695", below.line(SHIFT, Column.STATE));

            assertTwice(JobCase.of(who).says("meal_days", "100").says("shift_days", "114"), FULL);
        }
    }

    /** With the reduced rate 240 days cost less than the limit, so only the days count. */
    @Test
    void mealsAndShiftWorkTogetherAreNotMoreThanTheUsualDays() {
        JobCase usual = canteen(Who.ONE).says("meal_days", "120").says("shift_days", "120");
        assertReady("900", usual.line(REDUCED, Column.STATE));
        assertReady("1800", usual.line(SHIFT, Column.STATE));

        assertTwice(canteen(Who.ONE).says("meal_days", "121").says("shift_days", "120"), REDUCED);
    }

    @Test
    void theDaysAreNotMoreThanTheWorkDaysOfTheUser() {
        JobCase same = JobCase.of(Who.TWO).says("travel_days", "10");
        same.says("meal_days", "5").says("shift_days", "5");
        assertReady("75", same.line(FULL, Column.STATE));
        assertReady("75", same.line(SHIFT, Column.STATE));

        assertTwice(same.says("shift_days", "6"), FULL);
        JobCase onlyMeals = JobCase.of(Who.TWO).says("travel_days", "10").says("meal_days", "11");
        assertCheck(GuideNotes.MEAL_AND_SHIFT, onlyMeals.line(FULL, Column.STATE));
    }

    /** What nobody can read could be a day that counts twice. */
    @ParameterizedTest
    @ValueSource(strings = {"shift_days", "travel_days"})
    void anUnreadableNumberBesideTheMealsIsNeverReady(String entry) {
        JobCase job = JobCase.of(Who.ONE).says("meal_days", "1").says(entry, "TEST");
        assertCheck(GuideNotes.ANSWER_MISSING, job.line(FULL, Column.STATE));
    }

    /** Box G decides about the amount of the meals, and so about the sum with the shift work. */
    @Test
    void anOpenBoxGKeepsShiftWorkWithMealsFromReady() {
        JobCase job = canteen(Who.ONE).unchecked("canteen").says("shift_days", "1");
        assertReady("15", job.line(SHIFT, Column.STATE));

        assertCheck(
                GuideNotes.CERTIFICATE_UNCLEAR,
                job.says("meal_days", "1").line(SHIFT, Column.STATE));
    }

    @Test
    void theRealRulesGiveAtMostNeedsCheck() {
        JobCase job = JobCase.of(Who.ONE).says("meal_days", "1").says("shift_days", "1");
        for (int line : List.of(FULL, SHIFT)) {
            GuideField field = job.line(new Rules2026(), line, Column.STATE);
            assertEquals(GuideFieldState.NEEDS_CHECK, field.state());
            assertEquals(francs("15"), field.amount());
            assertEquals(List.of(guide(), form()), field.sourceNeedIds());
        }
    }

    private static String guide() {
        return "ch-zh-tax.src.zh_guide_2026_part";
    }

    private static String form() {
        return "ch-zh-tax.src.zh_form_360_2026";
    }

    private static JobCase canteen(Who who) {
        return JobCase.withoutCertificate(who).certificate(Map.of("canteen", "true"));
    }

    private static void assertTwice(JobCase job, int mealLine) {
        for (Column column : COLUMNS) {
            assertCheck(GuideNotes.MEAL_AND_SHIFT, job.line(mealLine, column));
            assertCheck(GuideNotes.MEAL_AND_SHIFT, job.line(SHIFT, column));
        }
    }

    private static Optional<Money> francs(String amount) {
        return Optional.of(new Money(new BigDecimal(amount), "CHF"));
    }

    private static void assertReady(String amount, GuideField line) {
        assertEquals(francs(amount), line.amount());
        assertEquals(GuideFieldState.READY, line.state());
    }

    private static void assertCheck(String note, GuideField line) {
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state());
        assertEquals(Optional.of(note), line.noteKey());
    }

    private static void assertEmpty(GuideField line) {
        assertEquals(GuideFieldState.EMPTY, line.state());
        assertEquals(Optional.empty(), line.amount());
    }
}
