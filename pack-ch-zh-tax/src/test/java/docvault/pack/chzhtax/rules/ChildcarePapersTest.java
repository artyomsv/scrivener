package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.ChildAsserts.STATE;
import static docvault.pack.chzhtax.rules.ChildAsserts.assertDoubtInBoth;
import static docvault.pack.chzhtax.rules.ChildAsserts.assertReady;
import static docvault.pack.chzhtax.rules.ChildYear.child;
import static docvault.pack.chzhtax.rules.ChildYear.couple;
import static docvault.pack.chzhtax.rules.ChildYear.field;

import docvault.arch.Covers;
import docvault.pack.api.ValueFact;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-PAC-04: rule C23, which child a paper is for. docs/spec/07, sections 11 and 22 (G2). */
@Covers("FR-52")
class ChildcarePapersTest {

    private static final UUID CHILD = child(2013);

    @Test
    void onePaperCanNameTwoChildren() {
        ChildYear year =
                couple().born(2013, 2014)
                        .paper(
                                CHILD,
                                field("costs_flat", "false"),
                                field("costs_total", "25300.01"),
                                field("costs_total", "1.50", child(2014)),
                                field("meals_part", "0.50", child(2014)));
        assertReady("25301", year.line(STATE));
    }

    /** Two amounts and no name at one of them, or the name of an adult or of nobody. */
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

    private static void assertValues(ValueFact... values) {
        assertDoubtInBoth(ChildNotes.VALUES, couple().born(2013).paper(CHILD, values));
    }
}
