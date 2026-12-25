package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.DocumentTypeDef;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.SpecTable;
import docvault.pack.chzhtax.ZurichTaxPack;
import docvault.pack.chzhtax.rules.Paper.Choice;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** T-PAC-03: a line that nobody describes, or with a wrong name, would stay empty in silence. */
@Covers("FR-80")
class Inputs2026Test {

    private static final Map<String, DocumentTypeDef> TYPES =
            new ZurichTaxPack()
                    .documentTypes().stream()
                            .collect(Collectors.toMap(DocumentTypeDef::id, Function.identity()));

    private static final Set<String> PLACES =
            Form2026.SECTIONS.stream()
                    .flatMap(section -> section.all().stream())
                    .map(FormLine::place)
                    .collect(Collectors.toUnmodifiableSet());

    /** The questions, and the own amounts for the lines. */
    private static final Set<String> OWN_ENTRIES =
            OwnForms.definitions(Form2026.SECTIONS).stream()
                    .map(definition -> definition.id().substring(OwnForms.PREFIX.length()))
                    .collect(Collectors.toUnmodifiableSet());

    @Test
    void eachSupportedLineIsDescribedOnce() {
        assertEquals(
                Form2026.SECTIONS.stream()
                        .flatMap(section -> section.lines().stream())
                        .map(FormLine::place)
                        .distinct()
                        .sorted()
                        .toList(),
                Inputs2026.ALL.stream().map(LineInputs::line).sorted().toList());
    }

    @Test
    void eachNameIsKnown() {
        assertEquals(List.of(), problems(Inputs2026.ALL));
    }

    /** The planted faults. */
    @Test
    void anUnknownNameIsFound() {
        LineInputs broken =
                LineInputs.line("test.1")
                        .paper("test_type", "amount")
                        .paper("debt_statement", "test_field", Choice.yes("test_choice"))
                        .answers("test_answer")
                        .entries("test_entry", "line_999")
                        .lines("test", 2)
                        .compared("test", 3)
                        .always("test_type")
                        .build();

        assertEquals(
                List.of(
                        "test.1: amount of test_type",
                        "test.1: line_999",
                        "test.1: test.2",
                        "test.1: test.3",
                        "test.1: test_answer",
                        "test.1: test_choice of debt_statement",
                        "test.1: test_entry",
                        "test.1: test_field of debt_statement",
                        "test.1: test_type"),
                problems(List.of(broken)));
    }

    /** docs/spec/07, 6.6: a word that is in neither list would open both lines. */
    @Test
    void theChoicesHaveTheWordsOfTheSpecification() throws IOException {
        Map<String, Set<String>> written =
                SpecTable.rows(SpecTable.read(), "### 6.6 ", "### 6.7 ", 2).stream()
                        .collect(
                                Collectors.toMap(
                                        row -> SpecTable.code(row.getFirst()),
                                        row -> Set.copyOf(SpecTable.codes(row.getLast()))));
        List<Choice> choices =
                Inputs2026.ALL.stream()
                        .flatMap(inputs -> inputs.papers().stream())
                        .flatMap(paper -> paper.choices().stream())
                        .filter(choice -> !choice.equals(Choice.yes(choice.field())))
                        .filter(choice -> !choice.equals(Choice.no(choice.field())))
                        .toList();

        assertEquals(
                Set.of("cost_group", "kind", "premium_kind", "receiver_kind"),
                choices.stream().map(Choice::field).collect(Collectors.toSet()));
        choices.forEach(choice ->
                assertEquals(
                        written.get(choice.field()),
                        Stream.concat(choice.words().stream(), choice.others().stream())
                                .collect(Collectors.toSet())));
    }

    /** Else the guide does not see that the part is open, and a sum without it looks complete. */
    @Test
    void eachPartOfAFormulaIsAnInputOfItsLine() {
        List<Formula> formulas = new Rules2026().formulas();
        for (TestYear year : List.of(TestYear.single(), TestYear.couple())) {
            long parts =
                    formulas.stream()
                            .mapToLong(formula -> formula.parts(year.facts()).size())
                            .sum();
            assertTrue(parts > 20, "parts: " + parts);
            assertEquals(List.of(), strangeParts(formulas, year.facts()));
        }

        Formula broken =
                new LineSum(
                        "ch-zh-tax.line.premiums.607",
                        List.of("ch-zh-tax.line.premiums.601", "ch-zh-tax.line.premiums.605"));
        assertEquals(
                List.of("ch-zh-tax.line.premiums.607: ch-zh-tax.line.premiums.605"),
                strangeParts(List.of(broken), TestYear.single().facts()));
    }

    private static List<String> strangeParts(List<Formula> formulas, YearFacts facts) {
        Map<String, FormLine> lines =
                new Rules2026()
                        .sections().stream()
                                .flatMap(section -> section.all().stream())
                                .collect(Collectors.toMap(FormLine::id, Function.identity()));
        List<String> strange = new ArrayList<>();
        for (Formula formula : formulas) {
            FormLine line = lines.get(formula.lineId());
            LineInputs inputs = LineInputs.of(Inputs2026.ALL, line.place());
            for (String part : formula.parts(facts)) {
                FormLine other = lines.get(part);
                boolean known =
                        inputs.lines().contains(other.place())
                                || inputs.compared().contains(other.place());
                boolean sameColumn =
                        other.column() == line.column()
                                || other.column() == Column.BOTH
                                || line.column() == Column.BOTH;
                if (!known || !sameColumn) {
                    strange.add(formula.lineId() + ": " + part);
                }
            }
        }
        return strange;
    }

    private static List<String> problems(List<LineInputs> all) {
        Set<String> problems = new TreeSet<>();
        for (LineInputs inputs : all) {
            List<String> unknown = new ArrayList<>();
            inputs.papers().forEach(paper -> unknown.addAll(unknownFields(paper)));
            inputs.types().stream()
                    .filter(type -> !TYPES.containsKey("ch-zh-tax." + type))
                    .forEach(unknown::add);
            Stream.concat(inputs.answers().stream(), inputs.entries().stream())
                    .filter(entry -> !OWN_ENTRIES.contains(entry))
                    .forEach(unknown::add);
            Stream.concat(inputs.lines().stream(), inputs.compared().stream())
                    .filter(line -> !PLACES.contains(line))
                    .forEach(unknown::add);
            unknown.forEach(name -> problems.add(inputs.line() + ": " + name));
        }
        return List.copyOf(problems);
    }

    private static List<String> unknownFields(Paper paper) {
        DocumentTypeDef type = TYPES.get("ch-zh-tax." + paper.type());
        return Stream.concat(Stream.of(paper.field()), paper.choices().stream().map(Choice::field))
                .filter(field -> type == null || !type.fieldIds().contains("ch-zh-tax." + field))
                .map(field -> field + " of " + paper.type())
                .toList();
    }
}
