package docvault.pack.chzhtax;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.chzhtax.rules.RuleSets;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** T-PAC-08: a rule writes no note and no step without a text. */
@Covers({"FR-83", "NFR-65"})
class CodeKeysTest {

    @Test
    void eachNoteAndStepOfTheRulesHasAGermanText() throws IOException {
        Set<String> keys = CodeKeys.read();

        assertTrue(keys.contains("ch-zh-tax.note.answer_missing"));
        assertTrue(keys.contains("ch-zh-tax.step.own_entry"));
        assertTrue(keys.contains("ch-zh-tax.step.round_to_francs"));
        assertEquals(List.of(), CodeKeys.withoutText(keys, RuleSets.germanTexts().keySet()));
    }

    /** The planted faults. */
    @Test
    void aKeyWithoutATextIsFound() {
        Set<String> keys =
                CodeKeys.parse(
                        Map.of(
                                "Test.java",
                                """
                                String NOTE = "ch-zh-tax.note.test_a";
                                steps.add("test_b", operands, result);
                                return TestSteps.step(
                                        "test_c", operands, result);
                                """));

        assertEquals(
                List.of("ch-zh-tax.note.test_a", "ch-zh-tax.step.test_c"),
                CodeKeys.withoutText(keys, Set.of("ch-zh-tax.step.test_b")));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "steps.add(name, operands, result);",
                "return TestSteps.step(name, operands, result);",
                "steps.add(\n        flat ? \"test_a\" : \"test_b\", operands, result);"
            })
    void aStepWithoutAReadableKeyIsNotMissed(String code) {
        Map<String, String> files = Map.of("Test.java", code);

        assertThrows(IllegalStateException.class, () -> CodeKeys.parse(files));
    }
}
