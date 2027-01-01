package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.OverviewPapers.totals;
import static docvault.pack.chzhtax.rules.TestYear.CHILD;
import static docvault.pack.chzhtax.rules.TestYear.PARTNER;
import static docvault.pack.chzhtax.rules.TestYear.PRIMARY;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.Overview;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-PAC-02: money for a child, also on the paper of a parent (docs/spec/07, section 9.1). */
@Covers("FR-87")
class OverviewChildTest {

    private static final UUID SECOND = TestYear.id("TEST-child-2");

    private static final int YOUNG = 2010;

    /** The amount without a name can be the total of both children. */
    @Test
    void anAllowanceWithATotalBesideTheChildrenIsOpen() {
        TestPaper parts =
                allowance("1", PRIMARY)
                        .francs("amount", "0.01", CHILD)
                        .francs("amount", "0.01", SECOND);
        assertCounted("income_allowances", "0.02", parts.build());
        assertOpen(1, parts.francs("amount", "0.02").build());
    }

    @Test
    void oneAllowanceOnTwoPapersIsOpenIfOnlyOneNamesTheChild() {
        DocumentFact named = allowance("1", PRIMARY).francs("amount", "0.01", CHILD).build();

        assertOpen(2, named, allowance("2", PRIMARY).francs("amount", "0.01").build());
        assertOpen(2, named, allowance("2", PARTNER).francs("amount", "0.01").build());
        assertOpen(2, named, allowance("2", PARTNER).francs("amount", "0.01", CHILD).build());
        assertCounted(
                "income_allowances",
                "0.02",
                named,
                allowance("2", PRIMARY).francs("amount", "0.01", SECOND).build());
    }

    /** A certificate of the year for the child, and a bill of one month for a parent. */
    @Test
    void oneNurseryOnThePapersOfAChildAndAParentIsOpen() {
        DocumentFact year = nursery("1", CHILD).francs("costs_total", "0.02").build();

        for (UUID parent : List.of(PRIMARY, PARTNER)) {
            assertOpen(2, year, nursery("2", parent).francs("costs_total", "0.01").build());
        }
        assertCounted(
                "deduction_children",
                "0.03",
                year,
                nursery("2", PRIMARY).francs("costs_total", "0.01", SECOND).build());
        assertCounted(
                "deduction_children",
                "0.03",
                year,
                nursery("2", PRIMARY).issuer("TEST bbb").francs("costs_total", "0.01").build());
    }

    @Test
    void aChildWithMealsAndWithoutItsCostsIsCounted() {
        TestPaper paper =
                nursery("1", CHILD)
                        .francs("costs_total", "0.01")
                        .francs("meals_part", "0.01", SECOND);
        Overview found = family(paper.build());
        assertEquals(Map.of("deduction_children", new BigDecimal("0.01")), totals(found));
        assertEquals(1, found.uncheckedValues());

        assertCounted(
                "deduction_children", "0.02", paper.francs("costs_total", "0.01", SECOND).build());
    }

    private static void assertCounted(String section, String sum, DocumentFact... papers) {
        Overview found = family(papers);
        assertEquals(Map.of(section, new BigDecimal(sum)), totals(found));
        assertEquals(0, found.uncheckedValues());
    }

    private static void assertOpen(int count, DocumentFact... papers) {
        Overview found = family(papers);
        assertEquals(Map.of(), totals(found));
        assertEquals(count, found.uncheckedValues());
    }

    private static Overview family(DocumentFact... papers) {
        TestYear year =
                TestYear.couple().person(CHILD, "CHILD", YOUNG).person(SECOND, "CHILD", YOUNG);
        List.of(papers).forEach(year::document);
        return OverviewRules.of(year.facts());
    }

    private static TestPaper allowance(String name, UUID person) {
        return new TestPaper(name, "family_allowance", person)
                .issuer("TEST aaa")
                .word("paid_directly", ValueType.YES_NO, "true");
    }

    private static TestPaper nursery(String name, UUID person) {
        return new TestPaper(name, "childcare_statement", person).issuer("TEST aaa");
    }
}
