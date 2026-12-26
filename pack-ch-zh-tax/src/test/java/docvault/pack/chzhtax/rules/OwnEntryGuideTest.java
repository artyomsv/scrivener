package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.Step;
import docvault.pack.api.ValueFact;
import docvault.pack.chzhtax.rules.Formula.Result;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** docs/spec/07, 4.2: what the user typed never replaces a calculated line in silence. */
@Covers({"FR-80", "FR-81"})
class OwnEntryGuideTest {

    private static final Money ZERO = new Money(new BigDecimal("0.00"), "CHF");

    /** The calculation gives 0.00, and the own entry is 0.01. */
    private static final RuleSet ZERO_RULES =
            new TestRules(
                    Status.CONFIRMED,
                    line ->
                            new Result(
                                    List.of(
                                            new Step(
                                                    "ch-zh-tax.step.test",
                                                    "test",
                                                    List.of(),
                                                    ZERO)),
                                    Optional.empty()));

    @Test
    void theGuideUsesTheOwnEntryAndShowsBothNumbers() {
        TestYear year = TestYear.complete();
        assertEquals(Optional.of(ZERO), line(ZERO_RULES, year, "income.100").amount());

        GuideField line = line(ZERO_RULES, year.amount("line_100"), "income.100");
        assertEquals(GuideFieldState.READY, line.state());
        assertEquals(Optional.of(TestYear.AMOUNT), line.amount());
        assertEquals(Optional.of(GuideNotes.OWN_ENTRY_USED), line.noteKey());
        assertEquals(
                List.of(ZERO, TestYear.AMOUNT), line.steps().stream().map(Step::result).toList());
        assertEquals(
                List.of(Optional.of("ch-zh-tax.own.line_100")),
                line.steps().getLast().operands().stream().map(Operand::refId).toList());
    }

    /** The form has the code 220 in form 360 and in line 11.1, each with two columns. */
    @Test
    void anOwnEntryIsForEachLineWithItsCode() {
        Map<String, GuideField> guide =
                guide(new Rules2026(), TestYear.single().amount("line_220"));

        for (String id :
                List.of(
                        "job_costs.220.state",
                        "job_costs.220.federal",
                        "deductions.220.state",
                        "deductions.220.federal")) {
            assertEquals(Optional.of(TestYear.AMOUNT), guide.get(id).amount(), id);
            assertEquals(GuideFieldState.READY, guide.get(id).state(), id);
            // Line 11.1 takes the amount of form 360, so it has a calculation too.
            String note =
                    id.startsWith("deductions")
                            ? GuideNotes.OWN_ENTRY_USED
                            : GuideNotes.OWN_ENTRY_ONLY;
            assertEquals(Optional.of(note), guide.get(id).noteKey(), id);
        }
    }

    @Test
    void anOwnEntryNeverHidesAnUncheckedValue() {
        TestYear year =
                TestYear.single()
                        .paper(
                                "salary_certificate",
                                TestYear.PRIMARY,
                                Map.of(
                                        "side_job",
                                        "false",
                                        "period_from",
                                        "2026-01-01",
                                        "period_to",
                                        "2026-12-31"))
                        .amount("line_100");
        assertEquals(GuideFieldState.READY, line(new Rules2026(), year, "income.100").state());

        ValueFact salary =
                year.values().stream()
                        .filter(value -> value.fieldId().equals("ch-zh-tax.net_salary"))
                        .findFirst()
                        .orElseThrow();
        GuideField line =
                TestRules.guide(new Rules2026(), year.unchecked(salary.valueId()), year.entries())
                        .get("income.100");
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state());
        assertEquals(Optional.of(TestYear.AMOUNT), line.amount());
    }

    /** docs/spec/07, 4.2: without a paper too, the line needs its answers. */
    @Test
    void anOwnEntryNeverHidesAMissingAnswer() {
        TestYear year = TestYear.single().amount("line_376").amount("line_260");
        for (String id : List.of("deductions.376.state", "deductions.260.state")) {
            GuideField line = line(new Rules2026(), year, id);
            assertEquals(GuideFieldState.NEEDS_CHECK, line.state(), id);
            assertEquals(Optional.of(TestYear.AMOUNT), line.amount(), id);
        }

        year.says("shared_custody", "NO")
                .says("childcare_allowed", "YES")
                .says("pension_fund_p1", "NO");
        for (String id : List.of("deductions.376.state", "deductions.260.state")) {
            assertEquals(GuideFieldState.READY, line(new Rules2026(), year, id).state(), id);
        }
    }

    /**
     * Without a formula, checked papers and answers are not enough. The rules here never have one,
     * so the test stays the same when a line gets its calculation.
     */
    @Test
    void aLineWithoutACalculationIsNotReady() {
        Map<String, GuideField> guide = guide(TestRules.withoutFormulas(), TestYear.complete());
        Set<String> texts = Set.of("persons.pension_fund_p1", "persons.pension_fund_p2");

        assertTrue(guide.size() > 100, "lines: " + guide.size());
        guide.forEach((id, field) -> {
            assertEquals(
                    texts.contains(id) ? GuideFieldState.READY : GuideFieldState.NEEDS_CHECK,
                    field.state(),
                    id);
            assertEquals(Optional.empty(), field.amount(), id);
        });
        assertEquals(Optional.of("YES"), guide.get("persons.pension_fund_p1").text());
    }

    @Test
    void aPartOfAYearHasTheNoteAndNoTotal() {
        TestYear year = TestYear.complete().amount("line_163").says("full_year_zurich", "NO");
        Map<String, GuideField> guide = guide(ZERO_RULES, year);

        assertTrue(guide.containsKey("income.163"));
        assertTrue(
                guide.values().stream()
                        .allMatch(field ->
                                field.state() == GuideFieldState.NOT_SUPPORTED
                                        && field.noteKey()
                                                .equals(Optional.of(GuideNotes.PART_YEAR))));
        assertEquals(Optional.of(ZERO), guide.get("income.100").amount());
        for (String total : List.of("income.199", "income_total.390.federal", "assets.490")) {
            assertEquals(Optional.empty(), guide.get(total).amount(), total);
            assertEquals(List.of(), guide.get(total).steps(), total);
        }
    }

    @Test
    void eachPersonHasTheOwnPapers() {
        TestYear year =
                TestYear.couple()
                        .paper("salary_certificate", TestYear.PARTNER, Map.of("side_job", "false"));
        assertPointedAt(year, "income.101", "income.100", "income.102", "income.103");

        year.says("person1", TestYear.PARTNER.toString());
        assertPointedAt(year, "income.100", "income.101", "income.102", "income.103");
    }

    /** The pack does not guess: the paper stays visible at each line that it can belong to. */
    @Test
    void aPaperOfAnUnknownPersonOpensTheLinesOfBoth() {
        TestYear year = TestYear.couple().paper("pillar3a_certificate", TestYear.CHILD, Map.of());
        Map<String, GuideField> guide = guide(TestRules.confirmed(), year);

        for (String id : List.of("deductions.262", "deductions.263")) {
            assertEquals(GuideFieldState.NEEDS_CHECK, guide.get(id).state(), id);
            assertEquals(Optional.of(GuideNotes.ANSWER_MISSING), guide.get(id).noteKey(), id);
        }
    }

    @Test
    void theWordsOfAPaperChooseItsLine() {
        assertPointedAt(allowance("UNEMPLOYMENT", "true"), "income.140", "income.142");
        assertPointedAt(allowance("SERVICE", "true"), "income.142", "income.140");
        Map<String, GuideField> guide =
                guide(TestRules.confirmed(), allowance("UNEMPLOYMENT", "false"));
        assertEquals(GuideFieldState.EMPTY, guide.get("income.140").state());

        // An unknown word: nobody can say which of the two lines it is.
        guide = guide(TestRules.confirmed(), allowance("TEST-text", "true"));
        assertEquals(GuideFieldState.NEEDS_CHECK, guide.get("income.140").state());
        assertEquals(GuideFieldState.NEEDS_CHECK, guide.get("income.142").state());
    }

    /** Else a wrong reading "not paid directly" would hide the amount. */
    @Test
    void anUncheckedWordHidesNoAmount() {
        TestYear year = allowance("UNEMPLOYMENT", "false");
        ValueFact paid =
                year.values().stream()
                        .filter(value -> value.fieldId().equals("ch-zh-tax.paid_directly"))
                        .findFirst()
                        .orElseThrow();

        assertEquals(
                GuideFieldState.NEEDS_CHECK,
                TestRules.guide(
                                TestRules.confirmed(),
                                year.unchecked(paid.valueId()),
                                year.entries())
                        .get("income.140")
                        .state());
    }

    private static TestYear allowance(String kind, String paidDirectly) {
        return TestYear.single()
                .paper(
                        "daily_allowance",
                        TestYear.PRIMARY,
                        Map.of("kind", kind, "paid_directly", paidDirectly));
    }

    private static void assertPointedAt(TestYear year, String ready, String... empty) {
        Map<String, GuideField> guide = guide(TestRules.confirmed(), year);
        assertEquals(GuideFieldState.READY, guide.get(ready).state(), ready);
        for (String id : empty) {
            assertEquals(GuideFieldState.EMPTY, guide.get(id).state(), id);
        }
    }

    private static GuideField line(RuleSet rules, TestYear year, String id) {
        return guide(rules, year).get(id);
    }

    private static Map<String, GuideField> guide(RuleSet rules, TestYear year) {
        return TestRules.guide(rules, year.facts(), year.entries());
    }
}
