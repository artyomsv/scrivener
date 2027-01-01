package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.ChildAsserts.STATE;
import static docvault.pack.chzhtax.rules.ChildAsserts.assertDoubtInBoth;
import static docvault.pack.chzhtax.rules.ChildAsserts.assertReady;
import static docvault.pack.chzhtax.rules.ChildYear.child;
import static docvault.pack.chzhtax.rules.ChildYear.couple;
import static docvault.pack.chzhtax.rules.ChildYear.field;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Overview;
import docvault.pack.api.ValueFact;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-PAC-04: rule C23, which child a paper is for. docs/spec/07, sections 11 and 22 (G2). */
@Covers({"FR-52", "FR-87"})
class ChildcarePapersTest {

    private static final UUID CHILD = child(2013);

    @Test
    void onePaperCanNameTwoChildren() {
        ChildYear year =
                couple().born(2013, 2014)
                        .paper(
                                CHILD,
                                field("costs_flat", "false"),
                                field("costs_total", "25300.01", CHILD),
                                field("costs_total", "1.50", child(2014)),
                                field("meals_part", "0.50", child(2014)));
        assertReady("25301", year.line(STATE));
    }

    /** The amount without a name can be the total of both children. The sum stays visible. */
    @Test
    void anAmountWithoutANameBesideTheOneOfAChildIsAQuestion() {
        ValueFact parts = field("costs_flat", "false");
        ValueFact first = field("costs_total", "0.01", CHILD);
        ValueFact second = field("costs_total", "0.01", child(2014));
        assertTwice(couple().paper(CHILD, parts, field("costs_total", "0.01"), second));
        for (String part : List.of("meals_part", "subsidy")) {
            ValueFact other = field(part, "0.00", child(2014));
            assertTwice(couple().paper(CHILD, parts, first, second, field(part, "0.00"), other));
            assertReady(
                    "0",
                    couple().born(2013, 2014)
                            .paper(CHILD, parts, first, second, field(part, "0.00", CHILD), other)
                            .line(STATE));
        }
    }

    private static void assertTwice(ChildYear year) {
        for (String id : ChildAsserts.CHILDCARE) {
            GuideField line = year.born(2013, 2014).line(id);
            assertEquals(GuideFieldState.NEEDS_CHECK, line.state());
            assertEquals(Optional.of(GuideNotes.PAPER_TWICE), line.noteKey());
            assertTrue(line.amount().isPresent());
        }
    }

    /** Two amounts for one child, or the name of an adult or of nobody. */
    @Test
    void aPaperWithoutTheNameOfTheChildIsAQuestion() {
        ChildYear twice =
                couple().born(2013, 2014)
                        .paper(
                                CHILD,
                                field("costs_flat", "false"),
                                field("costs_total", "0.50"),
                                field("costs_total", "0.50"));
        assertDoubtInBoth(ChildNotes.CHILD_UNKNOWN, twice);
        assertDoubtInBoth(ChildNotes.CHILD_UNKNOWN, couple().born(2013).paper(null, "0.50"));
        for (UUID adult : List.of(TestYear.PRIMARY, TestYear.PARTNER)) {
            for (UUID person1 : List.of(TestYear.PRIMARY, TestYear.PARTNER)) {
                assertDoubtInBoth(
                        ChildNotes.CHILD_UNKNOWN,
                        couple().born(2013)
                                .says("person1", person1.toString())
                                .paper(CHILD, "0.50")
                                .paper(adult, "0.50"));
            }
        }
        ChildYear meals =
                couple().born(2013)
                        .paper(
                                CHILD,
                                field("costs_flat", "false"),
                                field("costs_total", "0.50"),
                                field("meals_part", "0.01", TestYear.PARTNER));
        assertDoubtInBoth(ChildNotes.CHILD_UNKNOWN, meals);
    }

    @Test
    void aFactThatIsMissingOrDoesNotFitIsAQuestion() {
        assertValues();
        assertValues(field("costs_total", "0.50"));
        assertValues(field("costs_flat", "TEST-text"), field("costs_total", "0.50"));
        assertValues(field("costs_flat", "false"), field("meals_part", "0.50"));
        assertValues(field("costs_flat", "false"), field("costs_total", "-0.01"));
        assertValues(
                field("costs_flat", "false"),
                field("costs_total", "0.50"),
                field("meals_part", "0.51"));
        assertValues(
                field("costs_flat", "false"),
                field("costs_total", "0.50"),
                field("meals_part", "0.25"),
                field("subsidy", "0.26"));
        assertValues(
                field("costs_flat", "true"),
                field("costs_total", "0.50"),
                field("meals_part", "0.01"));
        assertValues(
                field("costs_flat", "false"),
                field("costs_total", "0.50"),
                field("subsidy", "0.01"),
                field("subsidy", "0.01"));
    }

    /** The overview adds only the totals. The line needs the child and the parts too. */
    @Test
    void aPaperThatCountsInTheOverviewCanBeAQuestionHere() {
        for (UUID noChild : Arrays.asList(TestYear.PRIMARY, TestYear.PARTNER, null)) {
            ChildYear year = couple().born(2013).paper(noChild, "0.01");
            assertCounted("0.01", year);
            assertDoubtInBoth(ChildNotes.CHILD_UNKNOWN, year);
        }
        ValueFact first = field("costs_total", "0.01", CHILD);
        ValueFact second = field("costs_total", "0.01", child(2014));
        ValueFact parts = field("costs_flat", "false");
        ValueFact meals = field("meals_part", "0.02", CHILD);
        for (ChildYear year :
                List.of(
                        couple().paper(CHILD, first, second),
                        couple().paper(CHILD, parts, first, second, meals))) {
            year.born(2013, 2014);
            assertCounted("0.02", year);
            assertDoubtInBoth(ChildNotes.VALUES, year);
        }
    }

    private static void assertCounted(String sum, ChildYear year) {
        Overview overview = OverviewRules.of(year.facts());
        Map<String, BigDecimal> totals = Map.of("deduction_children", new BigDecimal(sum));
        assertEquals(totals, OverviewPapers.totals(overview));
        assertEquals(0, overview.uncheckedValues());
    }

    private static void assertValues(ValueFact... values) {
        assertDoubtInBoth(ChildNotes.VALUES, couple().born(2013).paper(CHILD, values));
    }
}
