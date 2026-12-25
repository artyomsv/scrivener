package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.chzhtax.SpecTable;
import docvault.pack.chzhtax.rules.EchMapping.Pair;
import docvault.pack.chzhtax.rules.EchMapping.Proof;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** T-PAC-07: the names of docs/spec/07, section 17, for a later export. */
@Covers("FR-84")
class EchMappingTest {

    private static final String NO_ELEMENT = "no element seen";

    /** A name of the older standard, or of an XML library. */
    private static final Pattern EXPORT =
            Pattern.compile("(?i)ech-?0119|jobExpensesPartner|javax\\.xml|org\\.w3c|org\\.xml");

    private static final List<FormLine> LINES =
            Form2026.SECTIONS.stream().flatMap(section -> section.lines().stream()).toList();

    @Test
    void thePairsAreThoseOfTheSpecification() throws IOException {
        Map<String, List<String>> written = pairs(SpecTable.read());

        assertEquals(32, written.size());
        assertEquals(written, known());
        assertEquals(EchMapping.PAIRS.size(), written.size());
    }

    /** The planted fault. */
    @Test
    void aChangeInTheSpecificationIsFound() throws IOException {
        String text = SpecTable.read().replace("| `debtInterests` |", "| `debtInterest` |");

        assertNotEquals(pairs(text), known());
    }

    @Test
    void eachSupportedLineHasAPairOrAReason() {
        assertEquals(List.of(), withoutBoth(LINES));
    }

    /** The planted fault: a new line of the form that nobody looked at. */
    @Test
    void aLineWithoutBothIsFound() {
        List<FormLine> lines = new ArrayList<>(LINES);
        lines.addAll(new SectionBuilder("assets", "TEST").one("", "9999", "TEST").build().all());

        assertEquals(List.of("assets.9999"), withoutBoth(lines));
    }

    @Test
    void theReasonsAreThoseOfTheSpecification() throws IOException {
        Map<String, String> written = new TreeMap<>();
        SpecTable.rows(SpecTable.read(), "## 17. ", "## 18. ", 3).stream()
                .filter(row -> row.getFirst().matches("`[a-z_]+`"))
                .forEach(row ->
                        written.put(
                                SpecTable.code(row.getFirst()) + ": " + row.get(1),
                                SpecTable.code(row.getLast())));
        Map<String, String> known = new TreeMap<>();
        EchMapping.WITHOUT_PAIR.forEach(row ->
                known.put(
                        row.section()
                                + ": "
                                + (row.codes().isEmpty()
                                        ? "all others"
                                        : String.join(", ", row.codes())),
                        row.gap().name()));

        assertEquals(EchMapping.WITHOUT_PAIR.size(), written.size());
        assertEquals(known, written);
    }

    @Test
    void line264HasNoElementInTheOlderStandard() {
        assertEquals(
                List.of("264"),
                EchMapping.PAIRS.stream()
                        .filter(pair -> pair.ech0119().isEmpty())
                        .map(Pair::code)
                        .toList());
    }

    /** Nobody has compared the texts of both standards yet (docs/spec/07, section 17). */
    @Test
    void noPairIsVerified() {
        assertTrue(EchMapping.PAIRS.stream().allMatch(pair -> pair.proof() == Proof.NOT_VERIFIED));
    }

    /** The pack cannot read or write a file at all: T-ARC-35. */
    @Test
    void noOtherClassKnowsTheStandard() throws IOException {
        List<String> found = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src", "main"))) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                if (EXPORT.matcher(Files.readString(file)).find()) {
                    found.add(file.getFileName().toString());
                }
            }
        }

        // The table itself is the positive control.
        assertEquals(List.of("EchMapping.java"), found);
    }

    private static Map<String, List<String>> known() {
        Map<String, List<String>> known = new TreeMap<>();
        EchMapping.PAIRS.forEach(pair ->
                known.put(pair.code(), List.of(pair.ech0278(), pair.ech0119().orElse(NO_ELEMENT))));
        return known;
    }

    private static List<String> withoutBoth(List<FormLine> lines) {
        return lines.stream()
                .filter(line -> EchMapping.pair(line).isEmpty())
                .filter(line -> EchMapping.gap(line).isEmpty())
                .map(FormLine::place)
                .distinct()
                .toList();
    }

    /** One code with its two names. Names with a comma are for one code each, in the same order. */
    private static Map<String, List<String>> pairs(String text) {
        Map<String, List<String>> pairs = new TreeMap<>();
        int start = text.indexOf("\n## 17. ");
        text.substring(start, text.indexOf("\n## 18. ", start))
                .lines()
                .filter(line -> line.matches("\\| \\d{3}.*"))
                .map(line -> line.split("\\|", -1))
                .forEach(cells -> {
                    List<String> codes =
                            Pattern.compile("\\d{3}")
                                    .matcher(cells[1])
                                    .results()
                                    .map(MatchResult::group)
                                    .toList();
                    for (int index = 0; index < codes.size(); index++) {
                        pairs.put(
                                codes.get(index),
                                List.of(
                                        name(cells[2], index, codes.size()),
                                        name(cells[3], index, codes.size())));
                    }
                });
        return pairs;
    }

    private static String name(String cell, int index, int codes) {
        String[] names = cell.replace("`", "").strip().split(", ", -1);
        return names.length == codes ? names[index] : String.join(", ", names);
    }
}
