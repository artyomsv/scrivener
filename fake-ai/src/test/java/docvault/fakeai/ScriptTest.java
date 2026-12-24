package docvault.fakeai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ScriptTest {

    @Test
    void readsTheAnswersInTheirOrder() {
        Script script =
                Script.parse(
                        """

                        # TEST-comment
                        kind: NO_USAGE
                        text: TEST-one: more


                        kind: RATE_LIMITED
                        # TEST-comment
                        text: TEST-two
                        retryAfterSeconds: 2\
                        """);

        assertEquals(
                List.of(AnswerKind.NO_USAGE, AnswerKind.RATE_LIMITED),
                script.answers().stream().map(ScriptedAnswer::kind).toList());
        assertEquals("TEST-one: more", script.answers().getFirst().field(ScriptedAnswer.TEXT));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "# TEST-only a comment",
                "text: TEST-no kind",
                "kind: OTHER\ntext: TEST-text",
                "kind: NO_USAGE",
                "kind: NO_USAGE\ntext: TEST-text\nother: TEST-field",
                "kind: NO_USAGE\ntext: TEST-one\ntext: TEST-two",
                "kind: NO_USAGE\nTEST-no field",
                "kind: TEXT\ntext: TEST-text\ninputTokens: -1\noutputTokens: 1",
                "kind: REDIRECT\nlocation: https://localhost/TEST-other",
            })
    void refusesAWrongScript(String text) {
        assertThrows(IllegalArgumentException.class, () -> Script.parse(text));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "no mark",
                "TEST-text with CHF 0.02",
                "TEST-text with CHF 5",
                "TEST-text with CHF -5",
                "TEST-text with 5 CHF",
                "TEST-text with 0.01 CHF 5",
                "TEST-text with 1'250.00",
                "TEST-text with 7,50 and more",
            })
    void refusesATextThatCouldLookReal(String text) {
        assertThrows(
                IllegalArgumentException.class,
                () -> Script.parse("kind: NO_USAGE\ntext: " + text));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "TEST-text with CHF 0.01, 0.00 and 0,01.",
                "TEST-text with 0.01 CHF",
                "CANARY-text of 01.01.1970, page 2",
            })
    void permitsAMadeUpText(String text) {
        assertEquals(1, Script.parse("kind: NO_USAGE\ntext: " + text).answers().size());
    }
}
