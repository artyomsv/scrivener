package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.ChildAsserts.assertDoubt;
import static docvault.pack.chzhtax.rules.ChildAsserts.assertReady;
import static docvault.pack.chzhtax.rules.ChildYear.child;
import static docvault.pack.chzhtax.rules.ChildYear.couple;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideFieldState;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-PAC-03 and T-PAC-04: who pays for a child, rule C30. Source: guide 2026, p. 19, number 24.1;
 * ZStB 34.1, no. 4, 12, 13 and 15; federal law (SR 642.11), art. 35, paragraph 1, letter a.
 */
@Covers({"FR-52", "FR-80", "FR-81"})
class ChildUpkeepTest {

    private static final String STATE = "income_total.370.state";
    private static final String FEDERAL = "income_total.370.federal";
    private static final List<String> BOTH = List.of(STATE, FEDERAL);
    private static final String EDUCATION = "adult_children_in_education";

    private static void assertAmounts(String state, String federal, ChildYear year) {
        assertReady(state, year.line(STATE));
        assertReady(federal, year.line(FEDERAL));
    }

    private static void assertEmpty(ChildYear year) {
        for (String id : BOTH) {
            assertEquals(GuideFieldState.EMPTY, year.line(id).state());
            assertEquals(Optional.empty(), year.line(id).amount());
        }
    }

    private static void assertOpen(String note, ChildYear year) {
        BOTH.forEach(id -> assertDoubt(note, year.line(id)));
    }

    @Test
    void yesGivesTheDeductionAndNoGivesNone() {
        assertAmounts("9400", "6800", couple().born(2010));
        assertEmpty(couple().born(2010).upkeep(2010, "NO"));
    }

    /** The other child must not hide the open one. */
    @Test
    void eachChildNeedsItsOwnAnswer() {
        assertOpen(GuideNotes.ANSWER_MISSING, couple().born(2010).upkeep(2010, ""));
        assertOpen(GuideNotes.ANSWER_MISSING, couple().born(2010, 2012).upkeep(2012, ""));
        assertAmounts("9400", "6800", couple().born(2010, 2012).upkeep(2012, "NO"));
        assertAmounts("18800", "13600", couple().born(2010, 2012));
    }

    @Test
    void aTextThatNobodyCanReadIsNoAnswer() {
        String yes = child(2010) + "=YES";
        for (String text :
                List.of("YES", yes + ",", yes + ";", child(2010) + "=yes", yes + "," + yes)) {
            assertOpen(
                    GuideNotes.ANSWER_MISSING, couple().born(2010).says(ChildUpkeep.ENTRY, text));
        }
        assertOpen(
                GuideNotes.ANSWER_MISSING,
                couple().born(2010).says(ChildUpkeep.ENTRY, yes + "," + child(2010) + "=NO"));
    }

    /** A person who left the household can still be in the text. */
    @Test
    void anAnswerForSomebodyElseChangesNothing() {
        assertAmounts("9400", "6800", couple().born(2010).upkeep(2015, "YES"));
        assertEmpty(couple().upkeep(2015, "YES"));
    }

    /** The answer cannot take the place of the education. */
    @Test
    void anAdultChildNeedsBoth() {
        ChildYear year = couple().born(2007);
        assertOpen(GuideNotes.ANSWER_MISSING, year);
        assertAmounts("9400", "6800", year.says(EDUCATION, "1"));
        assertEquals(Optional.of(UpkeepTexts.ADULT_MEANS), year.line(STATE).noteKey());

        assertEmpty(year.upkeep(2007, "NO"));
        assertOpen(GuideNotes.ANSWER_MISSING, year.upkeep(2007, ""));
    }

    /** Then the answer changes nothing, so nobody gets a question without need. */
    @Test
    void anAdultChildWithoutEducationNeedsNoAnswer() {
        assertEmpty(couple().born(2007).says(EDUCATION, "0").upkeep(2007, ""));
        assertEquals(Optional.empty(), couple().born(2010).line(STATE).noteKey());
    }

    /** A child born after the tax year does not count, whoever pays for it. */
    @Test
    void aChildOfTheNextYearNeedsNoAnswer() {
        assertAmounts("9400", "6800", couple().born(2010, 2027).upkeep(2027, ""));
    }

    /** Two adult children. The count does not say which of them is in education. */
    @ParameterizedTest
    @CsvSource({"2, YES, YES, 18800, 13600", "2, YES, NO, 9400, 6800", "1, YES, YES, 9400, 6800"})
    void aClearNumberOfAdultChildrenCounts(
            String educated, String first, String second, String state, String federal) {
        ChildYear year =
                couple().born(2006, 2007)
                        .says(EDUCATION, educated)
                        .upkeep(2006, first)
                        .upkeep(2007, second);

        assertAmounts(state, federal, year);
    }

    @Test
    void anUnclearAdultChildIsAQuestion() {
        ChildYear year = couple().born(2006, 2007, 2010).says(EDUCATION, "1").upkeep(2007, "NO");
        assertOpen(UpkeepTexts.WHICH_ADULT, year);

        assertAmounts("9400", "6800", year.upkeep(2006, "NO"));
    }

    /** With shared custody the pack has no rule, also if the user pays. */
    @Test
    void theAnswerDoesNotReplaceTheCustody() {
        ChildYear year = couple().born(2010).without("shared_custody");
        for (String id : BOTH) {
            assertEquals(GuideFieldState.NEEDS_CHECK, year.line(id).state());
        }
        year.says("shared_custody", "YES");
        for (String id : BOTH) {
            assertEquals(GuideFieldState.NOT_SUPPORTED, year.line(id).state());
        }
    }
}
