package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.SpecTable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-07: the sections and lines of the form of 2026 are those of docs/spec/07, 10.2. */
@Covers("FR-80")
class Form2026Test {

    private static final List<FormSection> SECTIONS = new Rules2026().sections();

    private static final List<List<String>> WRITTEN =
            SECTIONS.stream().map(Form2026Test::written).toList();

    @Test
    void theLinesAreThoseOfTheSpecification() throws IOException {
        List<List<String>> table = table(SpecTable.read());

        assertEquals(11, table.size());
        assertEquals(table, WRITTEN);
    }

    /** The planted faults: one in each kind of cell. */
    @ParameterizedTest
    @CsvSource(
            delimiter = ';',
            value = {
                "`debts`; `debt`",
                "Einkommensberechnung; Einkommen",
                "3200, 3201; 3201, 3200",
                "`children`; `child`",
                "614 (state); 614",
                "365 (federal); 365 (state)",
                "311, 312, 315; 311, 312",
                "2860, 2861; 2860"
            })
    void aChangeInTheSpecificationIsFound(String part, String other) throws IOException {
        String text = SpecTable.read();
        int section = text.indexOf("\n### 10.2 ");
        int place = text.indexOf(part, text.indexOf("\n| `persons`", section));
        assertTrue(section > 0 && place > section, part);

        String changed = text.substring(0, place) + other + text.substring(place + part.length());
        assertNotEquals(WRITTEN, table(changed), part);
    }

    @Test
    void eachIdIsThereOnceAndEachNameIsFilled() {
        assertEquals(List.of(), problems(SECTIONS));
    }

    /** The planted faults: a second line 250, a line without a name, a section twice. */
    @Test
    void aLineTwiceAndAnEmptyNameAreFound() {
        FormSection broken =
                new SectionBuilder("test", "TEST")
                        .two("12", "250", "TEST")
                        .openOnly(Column.FEDERAL, "13", "250", "TEST")
                        .one("14", "260", " ")
                        .build();

        assertEquals(
                List.of(
                        "ch-zh-tax.line.test.250.federal is there twice",
                        "ch-zh-tax.line.test.260 has no name",
                        "ch-zh-tax.sec.test is there twice"),
                problems(List.of(broken, new SectionBuilder("test", "TEST").build())));
    }

    /** docs/spec/07, 10.1. */
    @Test
    void theGuideShowsTheNamesOfTheForm() {
        Map<String, String> names =
                fields(2026).collect(Collectors.toMap(GuideField::id, GuideField::originalName));
        String jobCosts =
                "11.1 Berufsauslagen bei unselbständiger Erwerbstätigkeit - Person 1 (220)";

        assertEquals(jobCosts, names.get("ch-zh-tax.line.deductions.220.state"));
        assertEquals(jobCosts, names.get("ch-zh-tax.line.deductions.220.federal"));
        assertEquals("Total Privatschulden (3200)", names.get("ch-zh-tax.line.debts.3200"));
        assertEquals("Kinder in Ihrem Haushalt", names.get("ch-zh-tax.line.persons.children"));
    }

    /** docs/spec/07, 10.4. */
    @Test
    void theTotalsAreThoseOfTheSpecification() throws IOException {
        String sentence =
                SpecTable.read()
                        .lines()
                        .filter(line -> line.startsWith("Lines ") && line.contains(" are totals."))
                        .findFirst()
                        .orElseThrow();
        Set<String> written =
                Pattern.compile("\\d{3}")
                        .matcher(sentence.substring(0, sentence.indexOf(" are totals.")))
                        .results()
                        .map(MatchResult::group)
                        .collect(Collectors.toSet());

        assertEquals(7, written.size());
        assertEquals(
                written,
                SECTIONS.stream()
                        .flatMap(section -> section.all().stream())
                        .filter(line -> line.kind() == FormLine.Kind.TOTAL)
                        .map(FormLine::code)
                        .collect(Collectors.toSet()));
    }

    /** A line without a rule is not in the guide if nothing points to it. */
    @Test
    void theGuideOfAnEmptyYearHasOnlyLinesWithARule() {
        assertEquals(
                SECTIONS.stream()
                        .flatMap(section -> section.lines().stream())
                        .map(FormLine::id)
                        .toList(),
                fields(2026).map(GuideField::id).toList());
        assertEquals(
                Set.of(GuideFieldState.EMPTY),
                fields(2026).map(GuideField::state).collect(Collectors.toSet()));
        assertEquals(0, fields(2025).count());
    }

    private static Stream<GuideField> fields(int year) {
        return RuleSets.guide(new YearFacts(year, List.of(), List.of()), List.of()).stream()
                .flatMap(section -> section.fields().stream());
    }

    private static List<List<String>> table(String text) {
        return SpecTable.rows(text, "### 10.2 ", "### 10.3 ", 6).stream()
                .map(row -> row.stream().map(cell -> cell.replace("`", "")).toList())
                .toList();
    }

    private static List<String> written(FormSection section) {
        List<String> row = new ArrayList<>(List.of(section.shortId(), section.originalName()));
        for (List<FormLine> lines : List.of(section.lines(), section.notSupported())) {
            row.add(codes(lines, List.of("")));
            row.add(codes(lines, List.of(" two", " (state)", " (federal)")).replace(" two", ""));
        }
        return List.copyOf(row);
    }

    /** The codes in the order of the form whose columns are one of these. */
    private static String codes(List<FormLine> lines, List<String> columns) {
        Map<String, List<Column>> byCode = new LinkedHashMap<>();
        lines.forEach(line ->
                byCode.computeIfAbsent(line.code(), code -> new ArrayList<>()).add(line.column()));
        String codes =
                byCode.entrySet().stream()
                        .filter(entry -> columns.contains(columns(entry.getValue())))
                        .map(entry -> entry.getKey() + columns(entry.getValue()))
                        .collect(Collectors.joining(", "));
        return codes.isEmpty() ? "-" : codes;
    }

    /** Two columns are one field for the state tax and one for the federal tax, in this order. */
    private static String columns(List<Column> columns) {
        if (columns.equals(List.of(Column.BOTH))) {
            return "";
        }
        if (columns.equals(List.of(Column.STATE, Column.FEDERAL))) {
            return " two";
        }
        return columns.size() == 1
                ? columns.contains(Column.STATE) ? " (state)" : " (federal)"
                : " " + columns;
    }

    private static List<String> problems(List<FormSection> sections) {
        List<String> problems = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (FormSection section : sections) {
            check(section.id(), section.originalName(), ids, problems);
            Stream.concat(section.lines().stream(), section.notSupported().stream())
                    .forEach(line -> check(line.id(), line.name(), ids, problems));
        }
        return problems.stream().sorted().toList();
    }

    private static void check(String id, String name, Set<String> ids, List<String> problems) {
        if (!ids.add(id)) {
            problems.add(id + " is there twice");
        }
        if (name.isBlank()) {
            problems.add(id + " has no name");
        }
    }
}
