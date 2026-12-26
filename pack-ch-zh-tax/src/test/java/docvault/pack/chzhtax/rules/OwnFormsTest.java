package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.OwnEntryDef;
import docvault.pack.chzhtax.SpecTable;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-03: the own entries of docs/spec/07, 4.2. */
@Covers("FR-80")
class OwnFormsTest {

    private static final Map<String, OwnEntryDef> KNOWN =
            RuleSets.ownEntries(2026).stream()
                    .collect(
                            Collectors.toMap(
                                    entry -> entry.id().substring(OwnForms.PREFIX.length()),
                                    entry -> entry));

    @Test
    void theQuestionsAreThoseOfTheSpecification() throws IOException {
        Map<String, Boolean> written = new LinkedHashMap<>();
        for (List<String> row : SpecTable.rows(SpecTable.read(), "### 4.2 ", "## 5. ", 3)) {
            String first = SpecTable.code(row.getFirst());
            for (String code : SpecTable.codes(row.getFirst())) {
                String shortId = code.equals("_p2") ? first.replaceFirst("_p1$", "_p2") : code;
                written.put(shortId, row.get(1).startsWith("Money"));
            }
        }

        assertEquals(true, written.remove("line_<form code>"));
        assertEquals(40, written.size());
        assertEquals(
                written,
                OwnForms.QUESTIONS.keySet().stream()
                        .collect(Collectors.toMap(id -> id, id -> KNOWN.get(id).money())));
    }

    @Test
    void eachLineWithACodeHasAnOwnEntryButNoTotal() {
        assertTrue(KNOWN.get("line_100").money());
        assertEquals("ch-zh-tax.line.income.100", KNOWN.get("line_100").nameKey());
        assertTrue(KNOWN.containsKey("line_163"));
        assertEquals("ch-zh-tax.line.job_costs.220", KNOWN.get("line_220").nameKey());
        for (String none : List.of("line_199", "line_390", "line_490", "line_children")) {
            assertFalse(KNOWN.containsKey(none), none);
        }
        assertEquals(List.of(), RuleSets.ownEntries(2025));
    }

    @ParameterizedTest
    @CsvSource({
        "YES_NO, NO, yes",
        "YES, YES, NO",
        "COUNT, 0, -1",
        "COUNT, 240, 1.5",
        "DECIMAL, 1.5, '1,5'",
        "TRAVEL_KIND, NONE, TRAIN",
        "TRAVEL_REASON, HEALTH, TEST-text",
        "ASSET_COST_KIND, FLAT, BOTH",
        "CHILD_UPKEEP, 00000000-0000-0000-0000-000000000000=NO, YES",
        "PERSON, 00000000-0000-0000-0000-000000000000, TEST-text"
    })
    void aTextInAnotherFormIsNoAnswer(OwnKind kind, String good, String bad) {
        assertTrue(kind.reads(good));
        assertFalse(kind.reads(bad));
    }

    @Test
    void anAmountIsNoText() {
        assertFalse(OwnKind.MONEY.reads("0.01"));
        assertFalse(OwnKind.MONEY.reads(""));
    }
}
