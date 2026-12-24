package docvault.pack.chzhtax;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.SourceNeed;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-PAC-07: the official sources are those of docs/spec/07, section 18.1. */
@Covers("FR-50")
class SourcesTest {

    private static final ZurichTaxPack PACK = new ZurichTaxPack();

    private static final Pattern YEARS =
            Pattern.compile("(?<from>from )?(?<first>\\d{4})(?: to (?<last>\\d{4}))?");

    private static final Pattern TEXT =
            Pattern.compile("\"(ch-zh-tax\\.src\\.[^\"]+)\":\\s*\"[^\"]*[^\"\\s][^\"]*\"");

    @Test
    void theSourcesAreThoseOfTheSpecification() throws IOException {
        List<String> written = sourcesOf(SpecTable.read());

        assertEquals(28, written.size());
        assertEquals(written, Sources.ALL.stream().map(SourcesTest::line).toList());
    }

    @Test
    void aChangeInTheSpecificationIsFound() throws IOException {
        String text = SpecTable.read();
        for (String part : List.of("| 2013 to 2026 |", "| from 2027 |", "| `zh_form_370` | Ste")) {
            assertTrue(text.contains(part), part);
            String changed = text.replace(part, part.replaceFirst("20|370", "19"));

            assertNotEquals(
                    Sources.ALL.stream().map(SourcesTest::line).toList(), sourcesOf(changed), part);
        }
    }

    @ParameterizedTest
    @CsvSource({
        "zstb_32_1, 2012, 2013, 2026, 2027",
        "estv_circular_11, 2004, 2005, 2026, 2027",
        "estv_letter_220, 2025, 2026, 2027, 2028",
        "zh_guide_2025, 2024, 2025, 2025, 2026"
    })
    void aSourceThatEndedIsNotNeededLater(
            String shortId, int before, int first, int last, int after) {
        assertFalse(isNeeded(shortId, before));
        assertTrue(isNeeded(shortId, first));
        assertTrue(isNeeded(shortId, last));
        assertFalse(isNeeded(shortId, after));
    }

    @Test
    void aSourceWithoutAnEndIsNeededInEachLaterYear() {
        assertFalse(isNeeded("estv_circular_11a", 2026));
        assertTrue(isNeeded("estv_circular_11a", 2027));
        assertTrue(isNeeded("estv_circular_11a", 2100));
    }

    @ParameterizedTest
    @ValueSource(ints = {1900, 1999, 2101})
    void aYearWithoutSupportNeedsNoSource(int year) {
        assertEquals(List.of(), PACK.sources(year));
    }

    /** Else a line of the list would never be compared with the corpus. */
    @Test
    void eachSourceIsNeededInOneYear() {
        Set<SourceNeed> needed =
                IntStream.rangeClosed(1900, 2100)
                        .boxed()
                        .flatMap(year -> PACK.sources(year).stream())
                        .collect(Collectors.toSet());

        assertEquals(Set.copyOf(Sources.ALL), needed);
    }

    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void eachTitleHasAText(String language) throws IOException {
        Path file = Path.of("..", "ui", "src", "packs", "ch-zh-tax", language + ".ts");
        List<String> keys =
                TEXT.matcher(Files.readString(file)).results().map(text -> text.group(1)).toList();

        assertEquals(Sources.ALL.stream().map(SourceNeed::titleKey).toList(), keys);
    }

    /** The repository holds only the publisher, the title and the address of a source. */
    @Test
    void thePackHoldsNoFileOfASource() throws IOException {
        try (Stream<Path> files = Files.walk(Path.of("src", "main"))) {
            List<Path> others =
                    files.filter(Files::isRegularFile)
                            .filter(file -> !file.toString().endsWith(".java"))
                            .filter(file -> !file.endsWith("services/docvault.pack.api.Pack"))
                            .toList();

            assertEquals(List.of(), others);
        }
    }

    private static boolean isNeeded(String shortId, int year) {
        return PACK.sources(year).stream()
                .anyMatch(need -> need.id().equals("ch-zh-tax.src." + shortId));
    }

    private static List<String> sourcesOf(String text) {
        return SpecTable.rows(text, "### 18.1 ", "### 18.2 ", 5).stream()
                .map(row -> {
                    String shortId = SpecTable.code(row.get(0));
                    return String.join(
                            " | ",
                            "ch-zh-tax.src." + shortId,
                            row.get(1),
                            shortId.matches("(?:zh|zstb)_.*") ? "CH-ZH" : "CH",
                            years(row.get(3)));
                })
                .toList();
    }

    private static String years(String cell) {
        Matcher years = YEARS.matcher(cell);
        assertTrue(years.matches(), cell);
        String first = years.group("first");
        if (years.group("from") != null) {
            return first + " and later";
        }
        return first + " to " + (years.group("last") == null ? first : years.group("last"));
    }

    private static String line(SourceNeed need) {
        String first = String.valueOf(need.validFromYear());
        return String.join(
                " | ",
                need.id(),
                need.publisher(),
                need.jurisdiction(),
                need.validToYear().map(last -> first + " to " + last).orElse(first + " and later"));
    }
}
