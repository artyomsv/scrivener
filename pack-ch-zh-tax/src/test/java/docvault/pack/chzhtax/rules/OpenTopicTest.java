package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/** A topic closes the lines of the other topics only if it is sure (docs/spec/07, 10.2). */
@Covers({"FR-80", "FR-81"})
class OpenTopicTest {

    private static final Set<String> PENSION = Set.of("income.130", "income.134");

    /** A wrong word would else hide the line that is really open. */
    @ParameterizedTest
    @EnumSource(
            value = ValueState.class,
            names = {"MACHINE", "UNCLEAR", "CALCULATED"})
    void aTopicThatNobodyCheckedOpensTheLinesOfAllTopics(ValueState state) {
        TestYear year = paper("PENSION");
        Map<String, GuideField> guide = guide(year, state);

        assertEquals(allLines(), open(guide));
        assertEquals(PENSION, open(guide(year, ValueState.CHECKED)));
        for (GuideField line : guide.values()) {
            if (line.state() == GuideFieldState.NOT_SUPPORTED) {
                assertEquals(Optional.of(GuideNotes.TOPIC_UNCLEAR), line.noteKey(), line.id());
            }
        }
    }

    /** A person checked it, but no rule knows this word. */
    @Test
    void aCheckedWordThatThePackDoesNotKnowOpensAllTopics() {
        Map<String, GuideField> guide = guide(paper("TEST-text"), ValueState.CHECKED);

        assertEquals(allLinesOfPerson1(), open(guide));
        assertEquals(Optional.of(GuideNotes.TOPIC_UNKNOWN), guide.get("assets.510").noteKey());
    }

    /** The user typed the amount, but nobody said that it is the one of this paper. */
    @Test
    void anOwnEntryNeedsACheckUntilTheTopicIsSure() {
        TestYear year = paper("PENSION").amount("line_510");

        GuideField line = guide(year, ValueState.UNCLEAR).get("assets.510");
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state());
        assertEquals(Optional.of(GuideNotes.TOPIC_UNCLEAR), line.noteKey());

        GuideField sure = guide(year, ValueState.CHECKED).get("assets.510");
        assertEquals(GuideFieldState.READY, sure.state());
        assertEquals(Optional.of(GuideNotes.OWN_ENTRY_ONLY), sure.noteKey());
    }

    /** A line with no value of a paper would else look as if a person had checked all. */
    @ParameterizedTest
    @MethodSource("papersWithoutASureTopic")
    void anOwnEntryIsNotReadyWhileATopicIsNotSure(DocumentFact paper, String note) {
        for (String line : allLinesOfPerson1()) {
            String code = line.substring(line.indexOf('.') + 1);
            TestYear year = TestYear.single().document(paper).amount("line_" + code);

            List<GuideField> fields =
                    guide(year).entrySet().stream()
                            .filter(field -> withoutColumn(field.getKey()).equals(line))
                            .map(Map.Entry::getValue)
                            .toList();

            assertFalse(fields.isEmpty(), line);
            for (GuideField field : fields) {
                assertEquals(GuideFieldState.NEEDS_CHECK, field.state(), field.id());
                assertEquals(Optional.of(TestYear.AMOUNT), field.amount(), field.id());
                assertEquals(Optional.of(note), field.noteKey(), field.id());
            }
        }
    }

    /** Each line of the total has an amount, and one paper is still not clear. */
    @ParameterizedTest
    @MethodSource("papersWithoutASureTopic")
    void aTotalIsNotReadyWhileATopicIsNotSure(DocumentFact paper, String note) {
        assertEquals(GuideFieldState.READY, incomeWith(paperOf("PENSION")).state());

        GuideField total = incomeWith(paper);
        assertEquals(GuideFieldState.NEEDS_CHECK, total.state(), note);
        assertTrue(total.amount().isPresent());
    }

    /** The total of the income, with an own amount in each line that the paper can open. */
    private static GuideField incomeWith(DocumentFact paper) {
        TestYear year =
                TestYear.single()
                        .says("complete_income", "YES")
                        .says("full_year_zurich", "YES")
                        .document(paper);
        allLinesOfPerson1().stream()
                .filter(line -> line.startsWith("income."))
                .forEach(line -> year.amount("line_" + line.substring("income.".length())));
        return guide(year).get("income.199");
    }

    static List<Arguments> papersWithoutASureTopic() {
        return List.of(
                Arguments.of(paperOf(), GuideNotes.TOPIC_UNCLEAR),
                Arguments.of(paperOf("TEST-text"), GuideNotes.TOPIC_UNKNOWN),
                Arguments.of(paperOf("PENSION", "FOREIGN"), GuideNotes.TOPIC_UNCLEAR));
    }

    /** One paper with these checked topics. */
    private static DocumentFact paperOf(String... topics) {
        TestYear year = TestYear.single();
        for (String topic : topics) {
            year.paper("unsupported_tax_paper", TestYear.PRIMARY, Map.of("topic", topic));
        }
        return new DocumentFact(
                TestYear.id("TEST-paper"),
                "ch-zh-tax.unsupported_tax_paper",
                Optional.of(TestYear.PRIMARY),
                Optional.empty(),
                true,
                year.values());
    }

    /** The unclear paper is the first thing to look at. */
    @Test
    void ofTwoDoubtsTheUnclearPaperIsNamed() {
        for (List<DocumentFact> papers :
                List.of(
                        List.of(paperOf("TEST-text"), other(paperOf())),
                        List.of(paperOf(), other(paperOf("TEST-text"))))) {
            TestYear year = TestYear.single();
            papers.forEach(year::document);

            assertEquals(
                    Optional.of(GuideNotes.TOPIC_UNCLEAR), guide(year).get("assets.510").noteKey());
        }
    }

    private static DocumentFact other(DocumentFact paper) {
        return new DocumentFact(
                TestYear.id("TEST-other-paper"),
                paper.documentTypeId(),
                paper.personId(),
                paper.issuer(),
                paper.issuerChecked(),
                paper.values());
    }

    /** A sure paper says nothing of the other one. */
    @Test
    void oneUnclearPaperIsEnough() {
        TestYear year =
                paper("PENSION")
                        .paper(
                                "unsupported_tax_paper",
                                TestYear.PRIMARY,
                                Map.of("topic", "FOREIGN"));
        UUID foreign = year.values().getLast().valueId();

        Map<String, GuideField> guide =
                TestRules.guide(new Rules2026(), year.unchecked(foreign), year.entries());

        assertEquals(allLines(), open(guide));
        assertEquals(Optional.of(GuideNotes.TOPIC_UNCLEAR), guide.get("income.134").noteKey());
    }

    private static TestYear paper(String topic) {
        return TestYear.couple()
                .paper("unsupported_tax_paper", TestYear.PRIMARY, Map.of("topic", topic));
    }

    private static Map<String, GuideField> guide(TestYear year) {
        return TestRules.guide(new Rules2026(), year.facts(), year.entries());
    }

    private static Map<String, GuideField> guide(TestYear year, ValueState state) {
        return TestRules.guide(new Rules2026(), with(year.facts(), state), year.entries());
    }

    private static YearFacts with(YearFacts facts, ValueState state) {
        return new YearFacts(
                facts.year(),
                facts.persons(),
                facts.documents().stream().map(paper -> with(paper, state)).toList());
    }

    private static DocumentFact with(DocumentFact paper, ValueState state) {
        return new DocumentFact(
                paper.documentId(),
                paper.documentTypeId(),
                paper.personId(),
                paper.issuer(),
                paper.issuerChecked(),
                paper.values().stream().map(value -> with(value, state)).toList());
    }

    private static ValueFact with(ValueFact value, ValueState state) {
        return new ValueFact(
                value.valueId(),
                value.fieldId(),
                value.type(),
                value.text(),
                value.money(),
                state,
                value.personId(),
                value.row());
    }

    private static Set<String> allLines() {
        return lines(Open2026.RULES.topics());
    }

    private static Set<String> allLinesOfPerson1() {
        return lines(
                Open2026.RULES.topics().stream().filter(topic -> topic.who() != Who.TWO).toList());
    }

    private static Set<String> lines(List<OpenTopic> topics) {
        return topics.stream().flatMap(topic -> topic.lines().stream()).collect(Collectors.toSet());
    }

    private static Set<String> open(Map<String, GuideField> guide) {
        return guide.entrySet().stream()
                .filter(entry -> entry.getValue().state() == GuideFieldState.NOT_SUPPORTED)
                .map(entry -> withoutColumn(entry.getKey()))
                .collect(Collectors.toSet());
    }

    private static String withoutColumn(String line) {
        return line.replaceFirst("\\.(?:state|federal)$", "");
    }
}
