package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.chzhtax.SpecTable;
import docvault.pack.chzhtax.ZurichTaxPack;
import docvault.pack.chzhtax.rules.AttachmentRule.Need;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-11: the attachments are those of docs/spec/07, section 14. */
@Covers("FR-82")
class AttachmentTableTest {

    private static final Set<String> TYPES =
            new ZurichTaxPack()
                    .documentTypes().stream()
                            .map(type -> type.id().replace("ch-zh-tax.", ""))
                            .collect(Collectors.toUnmodifiableSet());

    @Test
    void theAttachmentsAreThoseOfTheSpecification() throws IOException {
        List<List<String>> table = table(SpecTable.read());

        assertEquals(13, table.size());
        assertEquals(table, written());
    }

    /** The planted faults: one in each cell. */
    @ParameterizedTest
    @CsvSource(
            delimiter = ';',
            value = {
                "| `allowances` |; | `allowance` |",
                "`daily_allowance`, `family_allowance`; `daily_allowance`",
                "`job_costs.213`, `job_costs.217`; `job_costs.213`",
                "`assets.470` | No; `assets.470` | If used"
            })
    void aChangeInTheSpecificationIsFound(String part, String other) throws IOException {
        String text = SpecTable.read();
        int place = text.indexOf(part, text.indexOf("\n## 14. "));
        assertTrue(place > 0, part);

        String changed = text.substring(0, place) + other + text.substring(place + part.length());
        assertNotEquals(written(), table(changed));
    }

    private static List<List<String>> table(String text) {
        return SpecTable.rows(text, "## 14. ", "## 15. ", 4).stream()
                .map(row ->
                        List.of(
                                SpecTable.code(row.getFirst()),
                                String.join(" ", types(row.get(1))),
                                String.join(" ", SpecTable.codes(row.get(2))),
                                row.get(3)))
                .toList();
    }

    private static List<String> types(String cell) {
        return SpecTable.codes(cell).stream().filter(TYPES::contains).toList();
    }

    private static List<List<String>> written() {
        return Attachments2026.ALL.stream()
                .map(rule ->
                        List.of(
                                rule.shortId(),
                                rule.papers().stream()
                                        .map(AttachmentRule.Kind::type)
                                        .collect(Collectors.joining(" ")),
                                String.join(" ", rule.lines()),
                                word(rule.need())))
                .toList();
    }

    private static String word(Need need) {
        return switch (need) {
            case IF_USED -> "If used";
            case WITH_PAPER -> "Always, if there is one";
            case NEVER -> "No";
        };
    }
}
