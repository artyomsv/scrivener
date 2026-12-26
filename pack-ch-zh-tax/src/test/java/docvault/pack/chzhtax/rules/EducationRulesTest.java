package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.EducationPapers.ADULTS;
import static docvault.pack.chzhtax.rules.EducationPapers.COLUMNS;
import static docvault.pack.chzhtax.rules.EducationPapers.CONFIRMED;
import static docvault.pack.chzhtax.rules.EducationPapers.answered;
import static docvault.pack.chzhtax.rules.EducationPapers.assertOpen;
import static docvault.pack.chzhtax.rules.EducationPapers.assertReady;
import static docvault.pack.chzhtax.rules.EducationPapers.francs;
import static docvault.pack.chzhtax.rules.EducationPapers.guide;
import static docvault.pack.chzhtax.rules.EducationPapers.limit;
import static docvault.pack.chzhtax.rules.EducationPapers.paper;
import static docvault.pack.chzhtax.rules.EducationPapers.text;
import static docvault.pack.chzhtax.rules.EducationPapers.total;
import static docvault.pack.chzhtax.rules.EducationPapers.year;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Operand;
import docvault.pack.api.Step;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * T-PAC-04: the rule C20 of docs/spec/07, section 11. Its sources are form 367 for 2026 and the
 * number 16.2 of the guide 2026. The limits come from the constants of section 12.
 */
@Covers({"FR-80", "FR-81"})
class EducationRulesTest {

    /** The costs are rounded to whole francs first, so one Rappen below the limit is the limit. */
    @Test
    void theLimitOfEachColumnIsTestedAtItsEdge() {
        for (String column : COLUMNS) {
            BigDecimal limit = limit(column);
            Map<String, BigDecimal> cases =
                    Map.of(
                            "0.00",
                            BigDecimal.ZERO,
                            "0.01",
                            BigDecimal.ZERO,
                            "0.50",
                            BigDecimal.ONE,
                            text(limit, "-1"),
                            limit.subtract(BigDecimal.ONE),
                            text(limit, "-0.01"),
                            limit,
                            text(limit, "0"),
                            limit,
                            text(limit, "0.01"),
                            limit,
                            text(limit, "1"),
                            limit);
            cases.forEach((costs, allowed) -> {
                for (int person = 0; person < 2; person++) {
                    Map<String, GuideField> guide = guide(year(person, costs, "0.00"));
                    String own = "education." + (2920 + person) + column;
                    for (String id : List.of(own, "education.292" + column, total(column))) {
                        assertReady(allowed, guide.get(id));
                    }
                }
            });
        }
    }

    @Test
    void theStepsNameTheLineTheConstantAndTheValues() {
        TestYear year = year(1, "0.50", "0.00");
        Map<String, GuideField> guide = guide(year);

        assertEquals(
                List.of(
                        Optional.of(year.values().getFirst().valueId()),
                        Optional.of(year.values().getLast().valueId())),
                Stream.of("education.2903", "education.2904")
                        .map(id -> guide.get(id).steps().getFirst().operands().getFirst().valueId())
                        .toList());
        GuideField line = guide.get("education.2921.federal");
        assertEquals(List.of("min", "round"), line.steps().stream().map(Step::operation).toList());
        List<Operand> operands = line.steps().getFirst().operands();
        assertEquals(Optional.of("ch-zh-tax.line.education.2905"), operands.getFirst().refId());
        assertEquals(
                Optional.of("ch-zh-tax.2026.education_limit.federal"),
                operands.getLast().constantId());
        assertEquals(List.of("ch-zh-tax.src.zh_form_367_2026"), line.sourceNeedIds());
    }

    /** Never a cost: more paid by others is always less to deduct. */
    @Test
    void whatOthersPaidIsTakenOff() {
        for (String column : COLUMNS) {
            BigDecimal limit = limit(column);
            for (int person = 0; person < 2; person++) {
                String id = "education." + (2920 + person) + column;
                assertReady(limit, guide(year(person, text(limit, "1"), "1")).get(id));
                assertReady(
                        limit.subtract(BigDecimal.ONE),
                        guide(year(person, text(limit, "1"), "2")).get(id));
                assertReady(BigDecimal.ZERO, guide(year(person, "0.50", "0.50")).get(id));
            }
        }
    }

    @Test
    void moreThanTheCostsOrBelowZeroIsAQuestion() {
        for (int person = 0; person < 2; person++) {
            String paid = "education." + (2902 + 3 * person);
            GuideField more = guide(year(person, "0.01", "0.50")).get(paid);
            assertOpen(more);
            assertEquals(Optional.of(IncomeTexts.PAID_BY_OTHERS), more.noteKey());

            Map<String, GuideField> below = guide(year(person, "0.01", "-0.50"));
            GuideField others = below.get("education." + (2901 + 3 * person));
            assertOpen(others);
            assertEquals(Optional.of(IncomeTexts.AMOUNT_UNUSABLE), others.noteKey());
            assertOpen(below.get(paid));
            assertOpen(below.get("deductions.292.state"));
        }
    }

    @Test
    void withoutTheAnswerThereIsNoDeduction() {
        for (int person = 0; person < 2; person++) {
            String entry = "education_allowed_p" + (person + 1);
            TestYear missing = year(person, "0.50", "0.00").without(entry);
            TestYear no = year(person, "0.50", "0.00").says(entry, "NO");
            for (String column : COLUMNS) {
                String own = "education." + (2920 + person) + column;
                assertEquals(
                        Optional.of(GuideNotes.ANSWER_MISSING), guide(missing).get(own).noteKey());
                for (String id : List.of(own, "education.292" + column, total(column))) {
                    assertOpen(guide(missing).get(id));
                    assertEquals(GuideFieldState.EMPTY, guide(no).get(id).state(), id);
                    assertEquals(Optional.empty(), guide(no).get(id).amount(), id);
                }
            }
        }
    }

    /** The answer of one person is not that of the other. */
    @Test
    void eachPersonHasTheOwnLimit() {
        TestYear year = TestYear.couple();
        for (int person = 0; person < 2; person++) {
            String costs = text(limit(".federal"), "1");
            year.document(paper("" + person, ADULTS.get(person)).francs("amount", costs).build())
                    .says("education_allowed_p" + (person + 1), "YES");
        }
        for (String column : COLUMNS) {
            BigDecimal both = limit(column).add(limit(column));
            assertReady(both, guide(year).get("education.292" + column));
            assertReady(both, guide(year).get(total(column)));
        }

        year.says("education_allowed_p2", "NO");
        for (String column : COLUMNS) {
            assertReady(limit(column), guide(year).get(total(column)));
        }
    }

    @Test
    void aPreliminaryLimitIsNotReady() {
        TestYear year = year(0, "0.50", "0.00");
        Map<String, GuideField> guide =
                TestRules.guide(new Rules2026(), year.facts(), year.entries());
        assertEquals(GuideFieldState.READY, guide.get("education.2902").state());
        assertEquals(GuideFieldState.NEEDS_CHECK, guide.get("education.2920.state").state());
        assertEquals(GuideFieldState.NEEDS_CHECK, guide.get("deductions.292.state").state());
        assertEquals(francs(BigDecimal.ONE), guide.get("deductions.292.state").amount());
    }

    @Test
    void oneUncheckedValueIsEnough() {
        for (int person = 0; person < 2; person++) {
            TestYear year = year(person, "0.50", "0.00");
            for (ValueFact value : year.values()) {
                Map<String, GuideField> guide =
                        TestRules.guide(CONFIRMED, year.unchecked(value.valueId()), year.entries());
                for (String column : COLUMNS) {
                    String own = "education." + (2920 + person) + column;
                    for (String id : List.of(own, "education.292" + column, total(column))) {
                        assertEquals(GuideFieldState.NEEDS_CHECK, guide.get(id).state(), id);
                    }
                }
            }
        }
    }

    /** Form 367 has one line for each person. The amount of one is not the amount of both. */
    @Test
    void anOpenPersonIsNamedAtTheTotal() {
        for (int person = 0; person < 2; person++) {
            TestYear open =
                    year(person, "0.50", "0.00")
                            .document(paper("2", ADULTS.get(1 - person)).build());
            Map<String, GuideField> guide = guide(open);
            Map<String, GuideField> complete = guide(year(person, "0.50", "0.00"));
            for (String column : COLUMNS) {
                for (String id : List.of("education.292" + column, total(column))) {
                    assertEquals(GuideFieldState.NEEDS_CHECK, guide.get(id).state(), id);
                    assertEquals(francs(BigDecimal.ONE), guide.get(id).amount(), id);
                    assertEquals(Optional.of(GuideNotes.PART_MISSING), guide.get(id).noteKey(), id);
                    assertEquals(Optional.empty(), complete.get(id).noteKey(), id);
                }
            }
        }
    }

    /** A bill without one of its two amounts, also beside a complete one. */
    @Test
    void aMissingAmountIsNotZero() {
        for (int person = 0; person < 2; person++) {
            UUID adult = ADULTS.get(person);
            for (TestPaper broken :
                    List.of(
                            new TestPaper("2", "education_cost", adult).francs("amount", "0.50"),
                            paper("2", adult))) {
                for (TestYear year :
                        List.of(
                                year(person, "0.50", "0.00").document(broken.build()),
                                answered().document(broken.build()))) {
                    assertOpen(guide(year).get("education." + (2902 + 3 * person)));
                    assertOpen(guide(year).get("deductions.292.state"));
                }
            }
        }
    }

    @Test
    void anOwnAmountForTheCostsAsksForTheOtherAmount() {
        TestYear year = answered().amount("line_2900");
        GuideField paid = guide(year).get("education.2902");
        assertOpen(paid);
        assertEquals(Optional.of(GuideNotes.ANSWER_MISSING), paid.noteKey());

        assertReady(BigDecimal.ZERO, guide(year.amount("line_2901")).get("education.2902"));
    }

    /** The deduction is for the own education of an adult, not for that of a child. */
    @Test
    void theCostsOfAChildAreNotThoseOfTheParent() {
        TestYear year =
                answered()
                        .person(TestYear.CHILD, "CHILD")
                        .document(
                                paper("1", TestYear.PRIMARY)
                                        .francs("amount", "0.50", TestYear.CHILD)
                                        .build());
        assertOpen(guide(year).get("education.2900"));
        assertOpen(guide(year).get("deductions.292.state"));
    }

    @Test
    void withoutPerson1NoLineHasAnAmount() {
        for (int person = 0; person < 2; person++) {
            Map<String, GuideField> guide = guide(year(person, "0.50", "0.00").without("person1"));
            for (String id : List.of("education.2900", "education.2903", "deductions.292.state")) {
                assertOpen(guide.get(id));
            }
        }
    }

    @Test
    void theOrderOfTheFactsChangesNothing() {
        TestYear year =
                year(0, "0.30", "0.01")
                        .document(paper("2", TestYear.PRIMARY).francs("amount", "0.30").build());
        YearFacts facts = year.facts();
        YearFacts reversed =
                new YearFacts(2026, facts.persons().reversed(), facts.documents().reversed());

        assertNotEquals(facts, reversed);
        assertEquals(
                TestRules.guide(CONFIRMED, facts, year.entries()),
                TestRules.guide(CONFIRMED, reversed, year.entries().reversed()));
        assertReady(BigDecimal.ONE, guide(year).get("education.2900"));
    }
}
