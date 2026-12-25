package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.chzhtax.SpecTable;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-09: the constants of 2026 are those of docs/spec/07, section 12. */
@Covers({"FR-52", "FR-80"})
class Constants2026Test {

    private static final Pattern READ_ON =
            Pattern.compile("## 12\\. Constants for 2026\\s+Read on (\\d{2}\\.\\d{2}\\.\\d{4})");

    private static final List<String> WRITTEN = written(new Rules2026().constants());

    @Test
    void theConstantsAreThoseOfTheSpecification() throws IOException {
        List<String> constants = constantsOf(SpecTable.read());

        assertEquals(62, constants.size());
        assertEquals(constants, WRITTEN);
    }

    /** The planted faults: one in each cell that the test compares. */
    @ParameterizedTest
    @CsvSource(
            quoteCharacter = '"',
            value = {
                "`travel_bicycle`, `travel_byke`",
                "CHF 5'200, CHF 5'201",
                "CHF 7.50 per day, CHF 7.05 per day",
                "3 per mille, 3%",
                "CHF 700 | same, CHF 700 | -",
                "`zstb_34_1` | Rz 44, `zstb_34_2` | Rz 44",
                "Rz 44, Rz 45",
                "Read on 25., Read on 24."
            })
    void aChangeInTheSpecificationIsFound(String part, String other) throws IOException {
        String text = SpecTable.read();
        int section = text.indexOf("\n## 12. ");
        int place = text.indexOf(part, section);
        assertTrue(section > 0 && place > section, part);

        String changed = text.substring(0, place) + other + text.substring(place + part.length());
        assertNotEquals(WRITTEN, constantsOf(changed), part);
    }

    /** The full-year guide was not there, so nobody could confirm a number (section 3.4). */
    @Test
    void noConstantIsConfirmed() {
        assertEquals(
                List.of(),
                new Rules2026()
                        .constants().stream()
                                .filter(constant -> constant.status() != Status.PRELIMINARY)
                                .map(RuleConstant::id)
                                .toList());
    }

    private static List<String> constantsOf(String text) {
        Matcher day = READ_ON.matcher(text);
        assertTrue(day.find(), "no read date");
        LocalDate readOn = LocalDate.parse(day.group(1), DateTimeFormatter.ofPattern("dd.MM.uuuu"));
        return SpecTable.rows(text, "## 12. ", "## 13. ", 6).stream()
                .flatMap(row -> constantsOf(row, readOn))
                .toList();
    }

    private static Stream<String> constantsOf(List<String> row, LocalDate readOn) {
        String id = "ch-zh-tax.2026." + SpecTable.code(row.get(0));
        String source = "ch-zh-tax.src." + SpecTable.code(row.get(3));
        String state = row.get(1);
        String federal = row.get(2);
        if (federal.equals("same")) {
            return Stream.of(line(id, Column.BOTH, state, source, row.get(4), readOn));
        }
        return Stream.of(
                        line(id + ".state", Column.STATE, state, source, row.get(4), readOn),
                        line(id + ".federal", Column.FEDERAL, federal, source, row.get(4), readOn))
                .filter(line -> !line.contains(" | - | "));
    }

    private static List<String> written(List<RuleConstant> constants) {
        return constants.stream()
                .map(constant ->
                        line(
                                constant.id(),
                                constant.column(),
                                value(constant),
                                constant.sourceNeedId(),
                                constant.sourcePlace(),
                                constant.readOn()))
                .toList();
    }

    private static String line(
            String id, Column column, String value, String source, String place, LocalDate readOn) {
        return String.join(" | ", id, column.name(), value, source, place, readOn.toString());
    }

    /** As the specification writes it, for example "CHF 5'200". */
    private static String value(RuleConstant constant) {
        String number =
                constant.value().toPlainString().replaceAll("(?<=\\d)(?=(?:\\d{3})+(?!\\d))", "'");
        return switch (constant.unit()) {
            case CHF -> "CHF " + number;
            case CHF_PER_DAY -> "CHF " + number + " per day";
            case CHF_PER_KM -> "CHF " + number + " per km";
            case PERCENT -> number + "%";
            case PER_MILLE -> number + " per mille";
            case DAYS -> number + " days";
            case YEARS -> number + " years";
        };
    }
}
