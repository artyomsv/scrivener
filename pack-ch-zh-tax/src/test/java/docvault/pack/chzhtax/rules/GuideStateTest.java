package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.Formula.Result;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** T-PAC-03: no line of the guide is ready with a value that nobody checked. */
@Covers({"FR-80", "FR-81"})
class GuideStateTest {

    private static final Set<String> LINES =
            Form2026.SECTIONS.stream()
                    .flatMap(section -> section.lines().stream())
                    .map(line -> line.id().replace("ch-zh-tax.line.", ""))
                    .collect(Collectors.toUnmodifiableSet());

    /** What comes only from the household or from an own entry. */
    private static final Set<String> WITHOUT_VALUE =
            Set.of(
                    "persons.children",
                    "persons.supported",
                    "job_costs.202.state",
                    "job_costs.202.federal",
                    "job_costs.204.state",
                    "job_costs.204.federal",
                    "job_costs.210.state",
                    "job_costs.210.federal",
                    "job_costs.213.state",
                    "job_costs.213.federal",
                    "job_costs.217.state",
                    "job_costs.217.federal",
                    "job_costs.222.state",
                    "job_costs.222.federal",
                    "job_costs.224.state",
                    "job_costs.224.federal",
                    "job_costs.230.state",
                    "job_costs.230.federal",
                    "job_costs.233.state",
                    "job_costs.233.federal",
                    "job_costs.237.state",
                    "job_costs.237.federal",
                    "income_total.370.state",
                    "income_total.370.federal",
                    "income_total.365.federal",
                    "assets.404",
                    "assets.412",
                    "assets.416");

    private static final TestYear COMPLETE = TestYear.complete();

    /** Without this test, the tests below would prove nothing: here each line is ready. */
    @Test
    void withAllCheckedAndAnsweredEachLineIsReady() {
        Map<String, GuideField> guide = confirmed(COMPLETE.facts(), COMPLETE.entries());

        assertEquals(LINES, guide.keySet());
        assertEquals(Set.of(), notReady(guide));
        assertEquals(List.of(TestRules.SOURCE), guide.get("deductions.250.state").sourceNeedIds());
    }

    @Test
    void oneUncheckedValueKeepsEachOfItsLinesFromReady() {
        Set<String> hit = new HashSet<>();
        Set<String> withValues = new HashSet<>();
        for (ValueFact value : COMPLETE.values()) {
            Map<String, GuideField> guide =
                    confirmed(COMPLETE.unchecked(value.valueId()), COMPLETE.entries());
            Set<String> open = notReady(guide);
            guide.forEach((id, field) -> {
                if (field.valueIds().contains(value.valueId())) {
                    withValues.add(id);
                    assertTrue(open.contains(id), id + " with " + value.fieldId());
                }
            });
            hit.addAll(open);
        }

        assertTrue(withValues.size() > 40, "lines with a value: " + withValues.size());
        Set<String> without = new HashSet<>(LINES);
        without.removeAll(hit);
        assertEquals(WITHOUT_VALUE, without);
    }

    /** The formula can name a value that the inputs of the line do not have. */
    @Test
    void anUncheckedValueInAStepIsFound() {
        UUID value = COMPLETE.values().getFirst().valueId();
        RuleSet rules =
                new TestRules(Status.CONFIRMED, line -> TestRules.result(TestRules.value(value)));
        YearFacts facts = COMPLETE.unchecked(value);

        assertEquals(
                Set.of(), notReady(TestRules.guide(rules, COMPLETE.facts(), COMPLETE.entries())));
        assertEquals(LINES, notReady(TestRules.guide(rules, facts, COMPLETE.entries())));
    }

    @Test
    void aPreliminaryConstantGivesAtMostNeedsCheck() {
        RuleSet rules =
                new TestRules(Status.PRELIMINARY, line -> TestRules.result(TestRules.constant()));

        assertEquals(
                Set.of(GuideFieldState.NEEDS_CHECK),
                states(TestRules.guide(rules, COMPLETE.facts(), COMPLETE.entries())));
    }

    @Test
    void anUnknownConstantLineOrEntryInAStepIsNeverReady() {
        for (String refId : List.of("ch-zh-tax.line.test.1", OwnForms.PREFIX + "line_163")) {
            RuleSet rules =
                    new TestRules(
                            Status.CONFIRMED, line -> TestRules.result(TestRules.reference(refId)));
            assertEquals(
                    LINES,
                    notReady(TestRules.guide(rules, COMPLETE.facts(), COMPLETE.entries())),
                    refId);
        }
    }

    @Test
    void aDoubtOfTheFormulaGivesNeedsCheckWithItsNote() {
        RuleSet rules =
                new TestRules(
                        Status.CONFIRMED,
                        line ->
                                new Result(
                                        TestRules.result(TestRules.constant()).steps(),
                                        Optional.of("ch-zh-tax.note.test")));
        GuideField line =
                TestRules.guide(rules, COMPLETE.facts(), COMPLETE.entries()).get("income.100");

        assertEquals(GuideFieldState.NEEDS_CHECK, line.state());
        assertEquals(Optional.of("ch-zh-tax.note.test"), line.noteKey());
        assertEquals(Optional.of(TestYear.AMOUNT), line.amount());
    }

    /** No result is not 0, so the line has no amount. */
    @Test
    void aFormulaWithoutAResultGivesAnEmptyLine() {
        RuleSet rules =
                new TestRules(Status.CONFIRMED, line -> new Result(List.of(), Optional.empty()));
        Map<String, GuideField> guide =
                TestRules.guide(rules, COMPLETE.facts(), COMPLETE.entries());

        assertEquals(GuideFieldState.EMPTY, guide.get("income.100").state());
        assertEquals(Optional.empty(), guide.get("income.100").amount());
    }

    @Test
    void aMissingOrUnreadableAnswerKeepsItsLinesFromReady() {
        Map<String, String> lines =
                Map.of(
                        "person1", "income.100",
                        "full_year_zurich", "income.199",
                        "pension_fund_p2", "deductions.261.state",
                        "education_allowed_p1", "education.2920.federal",
                        "complete_income", "income.199",
                        "complete_deductions", "deductions.299.state",
                        "complete_assets", "assets.460",
                        "travel_kind_p1", "job_costs.205.state",
                        "shared_custody", "deductions.376.federal");
        lines.forEach((entry, line) -> {
            TestYear year = TestYear.complete().without(entry);
            assertMissing(confirmed(year.facts(), year.entries()), entry, line);
            year.says(entry, "TEST-text");
            assertMissing(confirmed(year.facts(), year.entries()), entry, line);
        });
    }

    /** Rule C17: the limit of a couple needs the answer of both. */
    @Test
    void theLimitOfACoupleNeedsBothPensionFunds() {
        for (String entry : List.of("pension_fund_p1", "pension_fund_p2")) {
            TestYear year = TestYear.complete().without(entry);
            GuideField line = confirmed(year.facts(), year.entries()).get("premiums.611.state");
            assertEquals(GuideFieldState.NEEDS_CHECK, line.state(), entry);
            assertEquals(Optional.of(GuideNotes.ANSWER_MISSING), line.noteKey(), entry);
        }
    }

    /** Rule C07: a salary without a way of travel is a question, not a cost of nothing. */
    @Test
    void theTravelCostsOfASalaryNeedTheWayOfTravel() {
        TestYear year =
                TestYear.single()
                        .paper("salary_certificate", TestYear.PRIMARY, Map.of("side_job", "false"));
        GuideField line = confirmed(year.facts(), year.entries()).get("job_costs.205.state");
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state());
        assertEquals(Optional.of(GuideNotes.ANSWER_MISSING), line.noteKey());

        year.says("travel_kind_p1", "NONE");
        assertEquals(
                GuideFieldState.READY,
                confirmed(year.facts(), year.entries()).get("job_costs.205.state").state());
    }

    /** Rules C17 and C19: another paper than that of the amount decides about the line too. */
    @Test
    void anUncheckedValueThatOnlyDecidesIsEnough() {
        Map<String, String> lines =
                Map.of(
                        "pension_fund_purchase", "deductions.280.state",
                        "paid_ordinary", "premiums.611.state");
        lines.forEach((field, line) -> {
            ValueFact value =
                    COMPLETE.values().stream()
                            .filter(known -> known.fieldId().equals("ch-zh-tax." + field))
                            .findFirst()
                            .orElseThrow();
            Map<String, GuideField> guide =
                    confirmed(COMPLETE.unchecked(value.valueId()), COMPLETE.entries());
            assertEquals(GuideFieldState.NEEDS_CHECK, guide.get(line).state(), line);
        });
    }

    private static void assertMissing(Map<String, GuideField> guide, String entry, String line) {
        assertNotEquals(GuideFieldState.READY, guide.get(line).state(), entry + " " + line);
        assertTrue(
                guide.values().stream()
                        .map(GuideField::noteKey)
                        .anyMatch(Optional.of(GuideNotes.ANSWER_MISSING)::equals),
                entry);
    }

    /** Missing is not 0 (docs/spec/07, section 21). */
    @Test
    void aYearWithoutPapersHasNoReadyLineAndNoTotal() {
        TestYear year = TestYear.couple().person(TestYear.CHILD, "CHILD");
        for (RuleSet rules : List.of(new Rules2026(), TestRules.confirmed())) {
            Map<String, GuideField> guide =
                    TestRules.guide(rules, new YearFacts(2026, List.of(), List.of()), List.of());
            assertEquals(LINES, guide.keySet());
            assertEquals(Set.of(GuideFieldState.EMPTY), states(guide));
            assertTrue(guide.values().stream().allMatch(field -> field.amount().isEmpty()));
        }
        Map<String, GuideField> guide =
                TestRules.guide(new Rules2026(), year.facts(), year.entries());
        assertFalse(states(guide).contains(GuideFieldState.READY));
        // Rule C31: the couple itself is enough for the fixed amount.
        assertTrue(guide.remove("income_total.365.federal").amount().isPresent());
        assertTrue(guide.values().stream().allMatch(field -> field.amount().isEmpty()));
    }

    @Test
    void theSameFactsInAnotherOrderGiveTheSameGuide() {
        YearFacts facts = COMPLETE.facts();
        YearFacts reversed =
                new YearFacts(
                        2026,
                        facts.persons().reversed(),
                        facts.documents().stream()
                                .map(document ->
                                        new DocumentFact(
                                                document.documentId(),
                                                document.documentTypeId(),
                                                document.personId(),
                                                document.issuer(),
                                                document.values().reversed()))
                                .toList()
                                .reversed());
        List<OwnEntry> entries = COMPLETE.entries();

        assertNotEquals(facts, reversed);
        assertEquals(RuleSets.guide(facts, entries), RuleSets.guide(reversed, entries.reversed()));
    }

    private static Map<String, GuideField> confirmed(YearFacts facts, List<OwnEntry> entries) {
        return TestRules.guide(TestRules.confirmed(), facts, entries);
    }

    private static Set<String> notReady(Map<String, GuideField> guide) {
        return guide.entrySet().stream()
                .filter(entry -> entry.getValue().state() != GuideFieldState.READY)
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    private static Set<GuideFieldState> states(Map<String, GuideField> guide) {
        return guide.values().stream().map(GuideField::state).collect(Collectors.toSet());
    }
}
