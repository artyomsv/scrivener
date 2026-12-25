package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.ValueFact;
import docvault.pack.chzhtax.SpecTable;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** T-PAC-03: the lines that the pack knows and does not support. */
@Covers({"FR-80", "FR-81"})
class OpenLinesTest {

    private static final String PAPER = "unsupported_tax_paper";

    @Test
    void aPensionPaperMakesLine32NotSupported() {
        TestYear year = pension(TestYear.PRIMARY);

        assertEquals(Set.of("income.130", "income.134"), notSupported(year));
        GuideField line = guide(year).get("income.134");
        assertEquals("3.2 Renten / Pensionen - Person 1 (134)", line.originalName());
        assertEquals(year.values().stream().map(ValueFact::valueId).toList(), line.valueIds());
        assertEquals(Optional.empty(), line.amount());
        assertNotEquals(GuideFieldState.READY, guide(year).get("income.199").state());

        assertEquals(Set.of("income.131", "income.136"), notSupported(pension(TestYear.PARTNER)));
    }

    @Test
    void anOwnEntryMakesTheLineReadyWithANote() {
        TestYear year = pension(TestYear.PRIMARY).amount("line_134");
        GuideField line = guide(year).get("income.134");

        assertEquals(GuideFieldState.READY, line.state());
        assertEquals(Optional.of(TestYear.AMOUNT), line.amount());
        assertEquals(Optional.of(GuideNotes.OWN_ENTRY_ONLY), line.noteKey());

        UUID topic = year.values().getFirst().valueId();
        assertEquals(
                GuideFieldState.NEEDS_CHECK,
                TestRules.guide(new Rules2026(), year.unchecked(topic), year.entries())
                        .get("income.134")
                        .state());
    }

    /** An own entry can open a line that no paper opens. */
    @Test
    void anOpenLineIsThereOnlyIfSomethingPointsToIt() {
        assertFalse(guide(TestYear.single()).containsKey("income.163"));

        assertEquals(
                GuideFieldState.READY,
                guide(TestYear.single().amount("line_163")).get("income.163").state());
    }

    /** The lines stand where the form has them. */
    @Test
    void anOpenLineStandsInTheOrderOfTheForm() {
        TestYear year = pension(TestYear.PRIMARY);
        List<String> income =
                RuleSets.guide(year.facts(), year.entries()).get(1).fields().stream()
                        .map(field -> field.id().replace("ch-zh-tax.line.income.", ""))
                        .toList();

        assertEquals(
                List.of(
                        "100", "101", "102", "103", "130", "134", "140", "141", "142", "143", "150",
                        "199"),
                income);
    }

    @Test
    void aPaperWithoutAKnownTopicIsNotSilent() {
        TestYear year =
                TestYear.couple().paper(PAPER, TestYear.PRIMARY, Map.of("topic", "TEST-text"));

        assertEquals(
                Open2026.RULES.topics().stream()
                        .filter(topic -> topic.who() != Who.TWO)
                        .flatMap(topic -> topic.lines().stream())
                        .collect(Collectors.toSet()),
                notSupported(year).stream()
                        .map(id -> id.replaceFirst("\\.(?:state|federal)$", ""))
                        .collect(Collectors.toSet()));
    }

    @Test
    void childrenOutsideTheHouseholdAndSharedCustodyAreNotSupported() {
        Set<String> outside = Set.of("income_total.372.state", "income_total.372.federal");
        TestYear year = TestYear.single().says("children_outside_household", "0");
        assertEquals(Set.of(), notSupported(year));
        assertEquals(outside, notSupported(year.says("children_outside_household", "1")));
        assertEquals(outside, notSupported(year.says("children_outside_household", "TEST-text")));

        assertEquals(
                Set.of(
                        "deductions.376.state",
                        "deductions.376.federal",
                        "income_total.370.state",
                        "income_total.370.federal"),
                notSupported(TestYear.single().says("shared_custody", "YES")));
    }

    @Test
    void theLinesOfATopicAreThoseOfTheSpecification() throws IOException {
        Map<String, List<Set<String>>> written = new TreeMap<>();
        SpecTable.rows(SpecTable.read(), "### 10.2 ", "### 10.3 ", 3)
                .forEach(row ->
                        written.put(
                                SpecTable.code(row.getFirst()),
                                row.stream()
                                        .skip(1)
                                        .map(cell -> Set.copyOf(SpecTable.codes(cell)))
                                        .toList()));

        assertEquals(8, written.size());
        Map<String, List<Set<String>>> known = new TreeMap<>();
        written.keySet()
                .forEach(word ->
                        known.put(word, List.of(lines(word, Who.TWO), lines(word, Who.ONE))));
        assertEquals(written, known);
        assertEquals(
                written.keySet(),
                Open2026.RULES.topics().stream().map(OpenTopic::word).collect(Collectors.toSet()));
    }

    /** All lines of the topic without those of the other person. */
    private static Set<String> lines(String word, Who other) {
        return Open2026.RULES.topics().stream()
                .filter(topic -> topic.word().equals(word) && topic.who() != other)
                .flatMap(topic -> topic.lines().stream())
                .collect(Collectors.toSet());
    }

    private static TestYear pension(UUID person) {
        return TestYear.couple().paper(PAPER, person, Map.of("topic", "PENSION"));
    }

    private static Set<String> notSupported(TestYear year) {
        return guide(year).entrySet().stream()
                .filter(entry -> entry.getValue().state() == GuideFieldState.NOT_SUPPORTED)
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    private static Map<String, GuideField> guide(TestYear year) {
        return TestRules.guide(new Rules2026(), year.facts(), year.entries());
    }
}
