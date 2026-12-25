package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.ChildAsserts.CHILDCARE;
import static docvault.pack.chzhtax.rules.ChildAsserts.FEDERAL;
import static docvault.pack.chzhtax.rules.ChildAsserts.STATE;
import static docvault.pack.chzhtax.rules.ChildAsserts.assertDoubt;
import static docvault.pack.chzhtax.rules.ChildAsserts.assertDoubtInBoth;
import static docvault.pack.chzhtax.rules.ChildAsserts.assertReady;
import static docvault.pack.chzhtax.rules.ChildAsserts.results;
import static docvault.pack.chzhtax.rules.ChildYear.child;
import static docvault.pack.chzhtax.rules.ChildYear.couple;
import static docvault.pack.chzhtax.rules.ChildYear.field;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-PAC-03 and T-PAC-04: rule C23, line 376. Guide 2026, p. 17, number 16.6; ZStB 34.1, no. 42 to
 * 51. One unchecked value or one missing answer is enough.
 */
@Covers({"FR-52", "FR-80", "FR-81"})
class ChildcareTest {

    /** The child is 13 years old at the end of 2026: the last year in which all costs count. */
    private static final UUID CHILD = child(2013);

    @ParameterizedTest
    @CsvSource({
        "0.00, 0, 0",
        "0.01, 0, 0",
        "0.49, 0, 0",
        "0.50, 1, 1",
        "25299.49, 25299, 25299",
        "25299.99, 25300, 25300",
        "25300.00, 25300, 25300",
        "25300.01, 25300, 25300",
        "25799.49, 25300, 25799",
        "25799.99, 25300, 25800",
        "25800.00, 25300, 25800",
        "25800.01, 25300, 25800"
    })
    void theCostsCountUpToTheLimitOfTheColumn(String total, String state, String federal) {
        ChildYear year = couple().born(2013).paper(CHILD, total);

        assertReady(state, year.line(STATE));
        assertReady(federal, year.line(FEDERAL));
    }

    @Test
    void mealsAndTheMoneyOfOthersDoNotCount() {
        ChildYear year =
                couple().born(2013)
                        .paper(
                                CHILD,
                                field("costs_flat", "false"),
                                field("costs_total", "25300.01"),
                                field("meals_part", "0.50"),
                                field("subsidy", "0.02"));
        assertReady("25299", year.line(STATE));
        assertEquals(
                List.of("25299.49", "25299.49", "25299.49", "25299"), results(year.line(STATE)));
        assertEquals(4, year.line(STATE).valueIds().size());
    }

    /** ZStB 34.1, no. 44: 20% of a flat bill are living costs. 80% of 31'625 are the limit. */
    @ParameterizedTest
    @CsvSource({
        "0.01, 0.008, 0",
        "31624.99, 25299.992, 25300",
        "31625.00, 25300, 25300",
        "31625.01, 25300, 25300",
        "1.00, 0.8, 1"
    })
    void aFlatBillHasARuleOnlyForTheStateTax(String total, String exact, String amount) {
        ChildYear year =
                couple().born(2013)
                        .paper(CHILD, field("costs_flat", "true"), field("costs_total", total));

        assertReady(amount, year.line(STATE));
        assertEquals(exact, results(year.line(STATE)).get(1));
        assertDoubt(ChildNotes.FLAT, year.line(FEDERAL));
    }

    /** The year before, the year of the 14th birthday, and the year after. */
    @Test
    void onlyTheYearOfTheFourteenthBirthdayIsAQuestion() {
        assertReady("1", couple().born(2013).paper(child(2013), "0.50").line(STATE));
        assertReady("1", couple().born(2026).paper(child(2026), "0.50").line(FEDERAL));
        for (String id : CHILDCARE) {
            assertDoubt(ChildNotes.AGE, couple().born(2012).paper(child(2012), "0.50").line(id));
            GuideField older = couple().born(2011).paper(child(2011), "0.50").line(id);
            assertEquals(GuideFieldState.EMPTY, older.state());
            assertEquals(Optional.empty(), older.amount());
        }
    }

    /** One child in its 14th year is enough. An older one changes nothing. */
    @Test
    void theOtherChildrenKeepTheirCosts() {
        ChildYear year =
                couple().born(2013, 2011).paper(CHILD, "0.50").paper(child(2011), "25300.00");
        assertReady("1", year.line(STATE));

        year.born(2012);
        assertReady("1", year.line(STATE));
        assertDoubt(ChildNotes.AGE, year.paper(child(2012), "0.01").line(STATE));
    }

    /** The limit is for one child, and for all its papers together. */
    @Test
    void theLimitIsForEachChild() {
        ChildYear year =
                couple().born(2013, 2014).paper(CHILD, "25300.00").paper(CHILD, "25800.00");
        assertReady("25300", year.line(STATE));
        assertReady("25800", year.line(FEDERAL));

        year.paper(child(2014), "0.50");
        assertReady("25301", year.line(STATE));
        assertReady("25801", year.line(FEDERAL));
        year.paper(child(2014), "25800.00");
        assertReady("50600", year.line(STATE));
        assertReady("51600", year.line(FEDERAL));
    }

    /** The sum of 0.49 and 0.49 is rounded once, not each part. */
    @Test
    void onlyTheLineIsRounded() {
        ChildYear year = couple().born(2013, 2014).paper(CHILD, "0.49").paper(child(2014), "0.49");
        assertReady("1", year.line(STATE));
        assertEquals("0.98", results(year.line(STATE)).get(4));
    }

    /** No source says if the 20% come before or after the contribution. */
    @Test
    void aFlatBillWithAContributionHasNoRule() {
        ChildYear year =
                couple().born(2013)
                        .paper(
                                CHILD,
                                field("costs_flat", "true"),
                                field("costs_total", "0.50"),
                                field("subsidy", "0.01"));
        assertDoubtInBoth(ChildNotes.FLAT, year);
    }

    @Test
    void aChildNeedsAYearOfBirthThatFits() {
        ChildYear unknown = couple().person(CHILD, "CHILD", Optional.empty());
        assertDoubtInBoth(ChildNotes.BIRTH_YEAR, unknown.paper(CHILD, "0.50"));
        assertDoubtInBoth(ChildNotes.BIRTH_YEAR, couple().born(2027).paper(child(2027), "0.50"));
    }

    @Test
    void oneUncheckedValueIsEnough() {
        ChildYear year =
                couple().born(2013, 2014)
                        .paper(
                                CHILD,
                                field("costs_flat", "false"),
                                field("costs_total", "0.50"),
                                field("meals_part", "0.01"),
                                field("subsidy", "0.01"))
                        .paper(child(2014), "0.50");
        assertEquals(6, year.valueIds().size());
        for (String id : CHILDCARE) {
            assertEquals(GuideFieldState.READY, year.line(id).state());
            for (UUID value : year.valueIds()) {
                assertEquals(
                        GuideFieldState.NEEDS_CHECK,
                        year.guide(year.unchecked(value)).get(id).state());
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"shared_custody", "childcare_allowed"})
    void aMissingAnswerIsEnough(String entry) {
        ChildYear year = couple().born(2013).paper(CHILD, "0.50").without(entry);
        for (String id : CHILDCARE) {
            assertEquals(GuideFieldState.NEEDS_CHECK, year.line(id).state());
            assertEquals(Optional.of(GuideNotes.ANSWER_MISSING), year.line(id).noteKey());
        }
        year.says(entry, "TEST-text");
        assertEquals(GuideFieldState.NEEDS_CHECK, year.line(STATE).state());
    }

    @Test
    void withoutTheConditionThereIsNoDeduction() {
        ChildYear year = couple().born(2013).paper(CHILD, "0.50").says("childcare_allowed", "NO");
        for (String id : CHILDCARE) {
            assertEquals(GuideFieldState.EMPTY, year.line(id).state());
        }
    }

    @Test
    void sharedCustodyIsNotSupported() {
        ChildYear year = couple().born(2013).paper(CHILD, "0.50").says("shared_custody", "YES");
        for (String id : CHILDCARE) {
            assertEquals(GuideFieldState.NOT_SUPPORTED, year.line(id).state());
            assertEquals(Optional.empty(), year.line(id).amount());
        }
    }

    @Test
    void thePreliminaryConstantsKeepTheLineFromReady() {
        ChildYear year = couple().born(2013).paper(CHILD, "0.50");
        GuideField line = TestRules.guide(new Rules2026(), year.facts(), year.entries()).get(STATE);
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state());
        assertEquals(List.of("ch-zh-tax.src.zh_guide_2026_part"), line.sourceNeedIds());
    }

    @Test
    void anotherOrderOfTheFactsChangesNothing() {
        ChildYear year =
                couple().born(2013, 2014)
                        .paper(CHILD, "0.5")
                        .paper(CHILD, "0.01")
                        .paper(child(2014), "25300.01");
        assertNotEquals(year.facts(), year.reversed());
        assertEquals(year.guide(year.facts()), year.guide(year.reversed()));
    }
}
