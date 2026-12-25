package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.ChildYear.couple;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-PAC-03 and T-PAC-04: rules C30 and C31, lines 370 and 365. Guide 2026, p. 19, number 24.1, and
 * p. 20, number 24.3; ZStB 34.1, no. 4 to 12. One missing answer is enough.
 */
@Covers({"FR-52", "FR-80", "FR-81"})
class ChildDeductionTest {

    private static final String STATE = "income_total.370.state";
    private static final String FEDERAL = "income_total.370.federal";
    private static final List<String> BOTH = List.of(STATE, FEDERAL);
    private static final String COUPLE = "income_total.365.federal";
    private static final String ADULTS = "adult_children_in_education";

    @Test
    void eachMinorChildCounts() {
        assertReady("9400", couple().born(2009).line(STATE));
        assertReady("6800", couple().born(2009).line(FEDERAL));
        assertReady("9400", couple().born(2026).line(STATE));
        assertReady("28200", couple().born(2009, 2012, 2026).line(STATE));
        assertReady("20400", couple().born(2009, 2012, 2026).line(FEDERAL));
    }

    /** The child of 2008 is 18 years old at the end of 2026: it counts only in education. */
    @Test
    void anAdultChildNeedsTheAnswer() {
        ChildYear year = couple().born(2008);
        BOTH.forEach(id -> assertDoubt(GuideNotes.ANSWER_MISSING, year.line(id)));

        year.says(ADULTS, "TEST-text");
        BOTH.forEach(id -> assertDoubt(GuideNotes.ANSWER_MISSING, year.line(id)));

        year.says(ADULTS, "0");
        BOTH.forEach(id -> assertEquals(GuideFieldState.EMPTY, year.line(id).state()));

        year.says(ADULTS, "1");
        assertReady("9400", year.line(STATE));
        assertReady("6800", year.line(FEDERAL));
    }

    @ParameterizedTest
    @CsvSource({"0, 9400, 6800", "1, 18800, 13600", "2, 28200, 20400"})
    void minorsAndAdultsInEducationAreAdded(String adults, String state, String federal) {
        ChildYear year = couple().born(2009, 2008, 2007).says(ADULTS, adults);
        assertReady(state, year.line(STATE));
        assertReady(federal, year.line(FEDERAL));
    }

    @Test
    void moreAdultsInEducationThanAdultChildrenIsAQuestion() {
        for (ChildYear year :
                List.of(
                        couple().says(ADULTS, "1"),
                        couple().born(2009).says(ADULTS, "1"),
                        couple().born(2009, 2008).says(ADULTS, "2"))) {
            BOTH.forEach(id -> assertDoubt(ChildNotes.ADULT_CHILDREN, year.line(id)));
        }
    }

    @Test
    void aMissingYearOfBirthIsAQuestion() {
        ChildYear year = couple().born(2009).person(TestYear.CHILD, "CHILD", Optional.empty());
        BOTH.forEach(id -> assertDoubt(ChildNotes.BIRTH_YEAR, year.line(id)));
    }

    /** The return is made in the next year, so a younger child can be there. */
    @Test
    void aChildThatWasBornAfterTheYearDoesNotCount() {
        assertEquals(GuideFieldState.EMPTY, couple().born(2027).line(STATE).state());
        assertReady("9400", couple().born(2026, 2027).line(STATE));
    }

    @Test
    void aSupportedPersonIsNoChild() {
        ChildYear year = couple().person(TestYear.id("TEST-other"), "OTHER", Optional.of(2009));
        assertEquals(GuideFieldState.EMPTY, year.line(STATE).state());
        assertReady("9400", year.born(2009).line(STATE));
    }

    @Test
    void theCustodyDecides() {
        ChildYear year = couple().born(2009).without("shared_custody");
        for (String id : BOTH) {
            assertEquals(GuideFieldState.NEEDS_CHECK, year.line(id).state());
            assertEquals(Optional.of(GuideNotes.ANSWER_MISSING), year.line(id).noteKey());
        }
        year.says("shared_custody", "YES");
        for (String id : BOTH) {
            assertEquals(GuideFieldState.NOT_SUPPORTED, year.line(id).state());
            assertEquals(Optional.empty(), year.line(id).amount());
        }
    }

    /** They have a line of their own, for which the pack has no rule. */
    @Test
    void childrenOutsideTheHouseholdChangeOnlyTheirLine() {
        ChildYear year = couple().born(2009).says("children_outside_household", "1");
        assertReady("9400", year.line(STATE));
        for (String id : List.of("income_total.372.state", "income_total.372.federal")) {
            assertEquals(GuideFieldState.NOT_SUPPORTED, year.line(id).state());
        }
    }

    /** ZStB 34.1, no. 12, has the limits for an adult child. The line of the state tax names it. */
    @Test
    void theLineNamesItsSources() {
        assertEquals(
                List.of("ch-zh-tax.src.zstb_34_1", "ch-zh-tax.src.zh_guide_2026_part"),
                couple().born(2009).line(STATE).sourceNeedIds());
        assertEquals(
                List.of("ch-zh-tax.src.zh_guide_2026_part"),
                couple().born(2009).line(FEDERAL).sourceNeedIds());
    }

    @Test
    void theCoupleAmountIsOnlyInTheFederalColumn() {
        for (UUID person1 : List.of(TestYear.PRIMARY, TestYear.PARTNER)) {
            ChildYear year = couple().says("person1", person1.toString());
            assertReady("2800", year.line(COUPLE));
            assertEquals(
                    Set.of(COUPLE),
                    year.guide(year.facts()).keySet().stream()
                            .filter(id -> id.startsWith("income_total.365"))
                            .collect(Collectors.toSet()));
        }
    }

    @Test
    void onePersonHasNoCoupleAmount() {
        ChildYear year =
                new ChildYear()
                        .person(TestYear.PRIMARY, "PRIMARY", Optional.of(1970))
                        .born(2009)
                        .says("shared_custody", "NO");
        assertEquals(GuideFieldState.EMPTY, year.line(COUPLE).state());
        assertReady("9400", year.line(STATE));
    }

    @Test
    void thePreliminaryConstantsKeepTheLinesFromReady() {
        ChildYear year = couple().born(2009);
        for (String id : List.of(STATE, FEDERAL, COUPLE)) {
            GuideField line =
                    TestRules.guide(new Rules2026(), year.facts(), year.entries()).get(id);
            assertEquals(GuideFieldState.NEEDS_CHECK, line.state(), id);
            assertFalse(line.steps().isEmpty(), id);
        }
    }

    private static void assertDoubt(String note, GuideField line) {
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state());
        assertEquals(Optional.of(note), line.noteKey());
        assertEquals(Optional.empty(), line.amount());
    }

    private static void assertReady(String amount, GuideField line) {
        assertEquals(GuideFieldState.READY, line.state());
        assertEquals(0, new BigDecimal(amount).compareTo(line.amount().orElseThrow().amount()));
    }
}
