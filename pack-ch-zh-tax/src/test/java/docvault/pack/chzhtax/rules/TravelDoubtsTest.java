package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.JobCase.assertCheck;
import static docvault.pack.chzhtax.rules.JobCase.assertNoAmount;
import static docvault.pack.chzhtax.rules.JobCase.assertReady;
import static docvault.pack.chzhtax.rules.JobCase.by;
import static docvault.pack.chzhtax.rules.JobCase.francs;
import static docvault.pack.chzhtax.rules.JobCase.vehicle;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-PAC-04: rule C07. A missing or unclear answer never makes travel costs ready. Source: guide of
 * the canton for 2026, page 12, number 1, and form 360, numbers 1 and 7.
 */
@Covers({"FR-52", "FR-80", "FR-81"})
class TravelDoubtsTest {

    private static final List<Column> COLUMNS = List.of(Column.STATE, Column.FEDERAL);
    private static final String TICKET = "travel_ticket_cost";

    /** Each of them could hide a cross, or could be a cross that is none. */
    @ParameterizedTest
    @MethodSource("unclearCertificates")
    void anUnclearCertificateIsNeverReady(String name, UnaryOperator<JobCase> change) {
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            for (String kind : List.of("PUBLIC", "BICYCLE", "CAR")) {
                JobCase job =
                        change.apply(JobCase.withoutCertificate(who))
                                .says("travel_kind", kind)
                                .says("travel_reason", "HEALTH")
                                .says("travel_days", "1")
                                .says("travel_km_per_day", "1");
                if (kind.equals("PUBLIC")) {
                    job.amount(TICKET, new BigDecimal("0.01"));
                }
                int line = Map.of("PUBLIC", 1, "BICYCLE", 2, "CAR", 4).get(kind);
                for (Column column : COLUMNS) {
                    assertEquals(GuideFieldState.NEEDS_CHECK, job.line(line, column).state(), name);
                    assertEquals(GuideFieldState.NEEDS_CHECK, job.line(5, column).state(), name);
                }
            }
        }
    }

    static Stream<Arguments> unclearCertificates() {
        Map<String, String> crossed = Map.of("free_transport", "true");
        return Stream.of(
                unclear("none", job -> job),
                unclear("no F", job -> job.certificate(Map.of()).missing("free_transport")),
                unclear("F open", job -> job.certificate(Map.of()).unchecked("free_transport")),
                unclear("cross open", job -> job.certificate(crossed).unchecked("free_transport")),
                unclear("two", job -> job.certificate(Map.of()).certificate(crossed)),
                unclear("no job", job -> job.certificate(Map.of()).missing("side_job")),
                unclear("job open", job -> job.certificate(Map.of()).unchecked("side_job")),
                unclear("side job", job -> job.certificate(Map.of("side_job", "true"))));
    }

    private static Arguments unclear(String name, UnaryOperator<JobCase> change) {
        return Arguments.of(name, change);
    }

    @Test
    void aTicketAndAnotherOwnAmountContradict() {
        JobCase same = withPass("PUBLIC", "CHF").amount(TICKET, new BigDecimal("1.0"));
        assertReady(BigDecimal.ONE, same.line(1, Column.STATE));

        GuideField other =
                withPass("PUBLIC", "CHF")
                        .amount(TICKET, new BigDecimal("2.00"))
                        .line(1, Column.STATE);
        assertCheck(GuideNotes.TRAVEL_TICKET, other);
        assertEquals(francs(new BigDecimal("2")), other.amount());
        assertEquals(3, other.steps().size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"NONE", "BICYCLE", "CAR"})
    void aTicketWithAnotherWayOfTravelIsNotHidden(String kind) {
        assertNoAmount(GuideNotes.TRAVEL_TICKET, withPass(kind, "CHF").line(1, Column.STATE));
        assertNoAmount(
                GuideNotes.TRAVEL_TICKET,
                by(Who.TWO, kind).amount(TICKET, new BigDecimal("0.01")).line(1, Column.FEDERAL));
    }

    @Test
    void anAmountThatIsNoCostGivesNoResult() {
        assertNoAmount(GuideNotes.TRAVEL_TICKET, withPass("PUBLIC", "EUR").line(1, Column.STATE));
        assertNoAmount(
                GuideNotes.TRAVEL_TICKET,
                by(Who.ONE, "PUBLIC")
                        .amount(TICKET, new BigDecimal("-0.01"))
                        .line(1, Column.STATE));
        assertNoAmount(GuideNotes.ANSWER_MISSING, by(Who.ONE, "PUBLIC").line(1, Column.STATE));
    }

    @ParameterizedTest
    @CsvSource({
        "CAR, travel_reason",
        "CAR, travel_days",
        "CAR, travel_km_per_day",
        "MOTORCYCLE, travel_reason"
    })
    void aMotorVehicleWithoutAnAnswerIsNeverReady(String kind, String answer) {
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            JobCase job = by(who, kind);
            Stream.of("travel_reason", "travel_days", "travel_km_per_day")
                    .filter(name -> !name.equals(answer))
                    .forEach(name -> job.says(name, name.equals("travel_reason") ? "HEALTH" : "1"));
            for (Column column : COLUMNS) {
                assertNoAmount(GuideNotes.ANSWER_MISSING, job.line(4, column));
                assertEquals(GuideFieldState.NEEDS_CHECK, job.line(5, column).state());
                assertEquals(Optional.empty(), job.line(5, column).amount());
            }
            job.says(answer, "TEST-text");
            assertNoAmount(GuideNotes.ANSWER_MISSING, job.line(4, Column.STATE));
        }
    }

    @ParameterizedTest
    @EnumSource(names = {"ONE", "TWO"})
    void moreDaysThanUsualNeedACheck(Who who) {
        for (Column column : COLUMNS) {
            assertReady(new BigDecimal("179"), vehicle(who, "CAR", "239", "1").line(4, column));
            assertReady(new BigDecimal("180"), vehicle(who, "CAR", "240", "1").line(4, column));

            JobCase job = vehicle(who, "CAR", "241", "1");
            assertCheck(GuideNotes.TRAVEL_DAYS, job.line(4, column));
            assertEquals(francs(new BigDecimal("181")), job.line(4, column).amount());
            assertEquals(GuideFieldState.NEEDS_CHECK, job.line(5, column).state());
        }
    }

    /** Else the costs would be too low, and nobody would see it. */
    @Test
    void aTicketWithoutItsCostIsNotLeftOut() {
        TestPaper empty = new TestPaper("empty", "transport_pass", TestYear.PRIMARY);
        assertNoAmount(
                GuideNotes.TRAVEL_TICKET,
                withPass("PUBLIC", "CHF").paper(empty).line(1, Column.STATE));
        assertNoAmount(
                GuideNotes.TRAVEL_TICKET, by(Who.ONE, "CAR").paper(empty).line(1, Column.STATE));

        // The user looked at all tickets.
        assertReady(
                BigDecimal.ONE,
                by(Who.ONE, "PUBLIC")
                        .paper(empty)
                        .amount(TICKET, new BigDecimal("1.00"))
                        .line(1, Column.STATE));
    }

    /** The user did not say how the person travels. The line asks, but only for this person. */
    @Test
    void aTicketWithoutItsCostAsksForTheWayOfTravel() {
        TestPaper empty = new TestPaper("empty", "transport_pass", TestYear.PRIMARY);
        for (Column column : COLUMNS) {
            for (int line : List.of(1, 5)) {
                assertNoAmount(
                        GuideNotes.ANSWER_MISSING,
                        JobCase.of(Who.ONE).paper(empty).line(line, column));
                assertEquals(
                        GuideFieldState.EMPTY,
                        JobCase.of(Who.TWO).paper(empty).line(1, column).state());
            }
        }
    }

    /** Else the ticket would count for both adults. */
    @Test
    void aTicketOfAnotherPersonIsAQuestion() {
        for (UUID person : List.of(TestYear.CHILD, TestYear.id("TEST-unknown"))) {
            TestPaper other =
                    new TestPaper("other", "transport_pass", person).francs("amount", "1.00");
            for (Who who : List.of(Who.ONE, Who.TWO)) {
                for (Column column : COLUMNS) {
                    for (int line : List.of(1, 5)) {
                        assertNoAmount(
                                AssetTexts.OTHER_OWNER,
                                by(who, "PUBLIC").paper(other).line(line, column));
                    }
                }
            }
        }
    }

    /** The car has an amount, and the ticket beside it is not clear. */
    @Test
    void aTotalWithAnOpenPartHasNoAmount() {
        JobCase job = vehicle(Who.ONE, "CAR", "1", "10").pass("a", BigDecimal.ONE, "CHF");
        for (Column column : COLUMNS) {
            assertEquals(GuideFieldState.READY, job.line(4, column).state());
            assertNoAmount(GuideNotes.TRAVEL_TICKET, job.line(5, column));
        }
    }

    @ParameterizedTest
    @CsvSource({
        "TEST-1, TEST-1, 2026-01-01, 2026-01-01, true",
        "TEST-1, TEST-2, 2026-01-01, 2026-01-01, false",
        "'', '', 2026-01-01, 2026-01-02, true"
    })
    void twoPapersForOneTicketAreAQuestion(
            String number, String other, String from, String otherFrom, boolean twice) {
        GuideField line =
                by(Who.ONE, "PUBLIC")
                        .paper(ticket("1", number, from))
                        .paper(ticket("2", other, otherFrom))
                        .line(1, Column.STATE);
        if (twice) {
            assertCheck(GuideNotes.PAPER_TWICE, line);
            assertEquals(francs(BigDecimal.ONE), line.amount());
        } else {
            assertReady(BigDecimal.ONE, line);
        }
    }

    /** The pass of one month and of the next one. One bill for both is still one payment. */
    @ParameterizedTest
    @CsvSource({
        "'', '', 2026-02-01, false",
        "'', '', 2026-01-31, true",
        "TEST-1, TEST-1, 2026-02-01, true"
    })
    void twoTicketsWithoutACommonDayAreTwo(
            String number, String other, String from, boolean twice) {
        GuideField line =
                by(Who.ONE, "PUBLIC")
                        .paper(
                                ticket("1", number, "2026-01-01")
                                        .word("valid_to", ValueType.DATE, "2026-01-31"))
                        .paper(
                                ticket("2", other, from)
                                        .word("valid_to", ValueType.DATE, "2026-02-28"))
                        .line(1, Column.STATE);
        if (twice) {
            assertCheck(GuideNotes.PAPER_TWICE, line);
            assertEquals(francs(BigDecimal.ONE), line.amount());
        } else {
            assertReady(BigDecimal.ONE, line);
        }
    }

    /** Each person has a line, and the same ticket would be in both. */
    @Test
    void oneBillForTheTicketsOfTwoPersonsIsAQuestion() {
        for (String number : List.of("TEST-1", "TEST-2")) {
            TestPaper partner =
                    new TestPaper("2", "transport_pass", TestYear.PARTNER)
                            .issuer("TEST-issuer")
                            .francs("amount", "0.50")
                            .word("invoice_number", ValueType.IDENTIFIER, number);
            GuideField line =
                    by(Who.ONE, "PUBLIC")
                            .paper(ticket("1", "TEST-1", "2026-01-01"))
                            .paper(partner)
                            .line(1, Column.STATE);
            if (number.equals("TEST-1")) {
                assertCheck(GuideNotes.PAPER_TWICE, line);
            } else {
                assertEquals(GuideFieldState.READY, line.state());
            }
        }
    }

    private static TestPaper ticket(String name, String number, String from) {
        TestPaper paper =
                new TestPaper(name, "transport_pass", TestYear.PRIMARY)
                        .issuer("TEST-issuer")
                        .francs("amount", "0.50")
                        .word("valid_from", ValueType.DATE, from);
        return number.isEmpty()
                ? paper
                : paper.word("invoice_number", ValueType.IDENTIFIER, number);
    }

    private static JobCase withPass(String kind, String currency) {
        return by(Who.ONE, kind).pass("a", new BigDecimal("1.00"), currency);
    }
}
