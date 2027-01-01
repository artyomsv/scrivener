package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.IncomePapers.empty;
import static docvault.pack.chzhtax.rules.IncomePapers.francs;
import static docvault.pack.chzhtax.rules.IncomePapers.guide;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-PAC-04: one paper with two amounts of one field for one person, for example a part and its
 * total (docs/spec/07, section 11, "One paper, two amounts"). The rules C03, C07, C19 and C20.
 */
@Covers({"FR-80", "FR-81"})
class PartAndTotalTest {

    private static final String CENT = "0.01";
    private static final UUID SECOND_CHILD = TestYear.id("TEST-child-2");

    /** The sum stays visible with both amounts, and a person must look at it. */
    private static void assertAsks(GuideField line) {
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state(), line.id());
        assertEquals(Optional.of(GuideNotes.PAPER_TWICE), line.noteKey(), line.id());
        assertBoth(line);
    }

    private static void assertReady(GuideField line) {
        assertEquals(GuideFieldState.READY, line.state(), line.id() + " " + line.noteKey());
    }

    private static void assertBoth(GuideField line) {
        assertEquals(francs("0"), line.amount(), line.id());
        assertEquals(francs("0.02").get(), line.steps().getFirst().result(), line.id());
        assertEquals(2, line.steps().getFirst().operands().size(), line.id());
    }

    /** Two amounts of 0.00 are two readings too. Only a list does not ask about them. */
    @Test
    void twoAmountsOfZeroAsk() {
        TestPaper paper = empty("1", 142, TestYear.PRIMARY);
        GuideField line = allowance(142, paper.francs("amount", "0.00").francs("amount", "0.00"));
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state());
        assertEquals(Optional.of(GuideNotes.PAPER_TWICE), line.noteKey());
    }

    private static GuideField allowance(int code, TestPaper paper) {
        TestYear year =
                TestYear.couple()
                        .person(TestYear.CHILD, "CHILD", 2015)
                        .person(SECOND_CHILD, "CHILD", 2016)
                        .document(paper.build());
        return guide(year).get("income." + code);
    }

    @ParameterizedTest
    @ValueSource(ints = {140, 142})
    void anAllowanceAsks(int code) {
        assertAsks(
                allowance(
                        code,
                        empty("1", code, TestYear.PRIMARY)
                                .francs("amount", CENT)
                                .francs("amount", CENT)));
    }

    /** Two children, so two allowances. */
    @Test
    void twoNamedChildrenAreTwoAllowances() {
        GuideField line =
                allowance(
                        142,
                        empty("1", 142, TestYear.PRIMARY)
                                .francs("amount", CENT, TestYear.CHILD)
                                .francs("amount", CENT, SECOND_CHILD));
        assertReady(line);
        assertBoth(line);
        assertEquals(Optional.empty(), line.noteKey());
    }

    /** An amount without a child, or with the name of the parent, can be the total. */
    @Test
    void anAllowanceOfOneChildBesideOneWithoutAChildAsks() {
        assertAsks(
                allowance(
                        142,
                        empty("1", 142, TestYear.PRIMARY)
                                .francs("amount", CENT, TestYear.CHILD)
                                .francs("amount", CENT)));
        assertAsks(
                allowance(
                        142,
                        empty("1", 142, TestYear.PRIMARY)
                                .francs("amount", CENT, TestYear.CHILD)
                                .francs("amount", CENT, TestYear.PRIMARY)));
        assertAsks(
                allowance(
                        142,
                        empty("1", 142, TestYear.PRIMARY)
                                .francs("amount", CENT, TestYear.CHILD)
                                .francs("amount", CENT, TestYear.CHILD)));
    }

    private static Map<String, GuideField> course(TestPaper paper) {
        return EducationPapers.guide(EducationPapers.answered().document(paper.build()));
    }

    private static TestPaper course() {
        return new TestPaper("1", "education_cost", TestYear.PRIMARY);
    }

    /** The costs and the part of others are two lines, and each of them asks for itself. */
    @Test
    void aCourseAsks() {
        Map<String, GuideField> costs =
                course(
                        course().francs("amount", CENT)
                                .francs("amount", CENT)
                                .francs("paid_by_others", "0.00"));
        assertAsks(costs.get("education.2900"));
        assertReady(costs.get("education.2901"));
        assertEquals(GuideFieldState.NEEDS_CHECK, costs.get("deductions.292.state").state());

        Map<String, GuideField> others =
                course(
                        course().francs("amount", CENT)
                                .francs("paid_by_others", CENT)
                                .francs("paid_by_others", CENT));
        assertReady(others.get("education.2900"));
        assertAsks(others.get("education.2901"));
    }

    /** Each person has one amount, and each line has only its own. */
    @Test
    void aCourseOfTwoNamedPersonsIsTwoAmounts() {
        TestPaper paper =
                course().francs("amount", CENT, TestYear.PRIMARY)
                        .francs("amount", CENT, TestYear.PARTNER)
                        .francs("paid_by_others", "0.00", TestYear.PRIMARY)
                        .francs("paid_by_others", "0.00", TestYear.PARTNER);
        for (String line : List.of("education.2900", "education.2903")) {
            assertReady(course(paper).get(line));
        }
    }

    private static TestPaper ticket() {
        return new TestPaper("1", "transport_pass", TestYear.PRIMARY)
                .francs("amount", CENT)
                .francs("amount", CENT);
    }

    @ParameterizedTest
    @CsvSource({"STATE", "FEDERAL"})
    void aBillForTicketsAsks(Column column) {
        JobCase job = JobCase.by(Who.ONE, "PUBLIC").paper(ticket());
        assertAsks(job.line(1, column));
        assertEquals(GuideFieldState.NEEDS_CHECK, job.line(5, column).state());
    }

    /** Two real tickets: the person types the same sum, and the question is answered. */
    @Test
    void theOwnCostOfTheTicketsEndsTheQuestion() {
        assertReady(
                JobCase.by(Who.ONE, "PUBLIC")
                        .paper(ticket())
                        .amount("travel_ticket_cost", new BigDecimal("0.02"))
                        .line(1, Column.STATE));
    }

    @Test
    void aBillForTheTicketsOfTwoNamedPersonsIsTwoAmounts() {
        TestPaper paper =
                new TestPaper("1", "transport_pass", TestYear.PRIMARY)
                        .francs("amount", CENT, TestYear.PRIMARY)
                        .francs("amount", CENT, TestYear.PARTNER);
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            assertReady(JobCase.by(who, "PUBLIC").paper(paper).line(1, Column.STATE));
        }
    }

    private static GuideField purchase(UUID first, UUID second, String column) {
        return PensionCase.couple()
                .paper(
                        new TestPaper("1", "pension_fund_purchase", TestYear.PRIMARY)
                                .francs("amount", CENT, first)
                                .francs("amount", CENT, second))
                .line("deductions.280." + column);
    }

    @ParameterizedTest
    @ValueSource(strings = {"state", "federal"})
    void aPurchaseIntoThePensionFundAsks(String column) {
        assertAsks(purchase(TestYear.PRIMARY, TestYear.PRIMARY, column));

        GuideField two = purchase(TestYear.PRIMARY, TestYear.PARTNER, column);
        assertReady(two);
        assertBoth(two);
    }
}
