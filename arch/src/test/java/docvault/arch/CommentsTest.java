package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** In all samples, CANARY- is a comment and TEST- is not. */
class CommentsTest {

    @ParameterizedTest
    @ValueSource(strings = {"Test.java", "test.gradle.kts", "Test.kt"})
    void java(String path) {
        assertOnlyCommentsGo(
                path,
                """
                /** CANARY-1
                 * CANARY-2 "
                 */
                String a = "TEST-1 // TEST-2 \\" /* TEST-3"; // CANARY-3
                char quote = '"'; /* CANARY-4 */ int b = 0; call("TEST-4");
                String c = \"""
                    " // TEST-5
                    \"""; // CANARY-5
                """,
                5);
    }

    @Test
    void sql() {
        assertOnlyCommentsGo(
                "V1__test.sql",
                """
                SELECT 'it''s -- TEST-1', "TEST-2 /*" -- CANARY-1
                /* CANARY-2
                   CANARY-3 ' */ FROM test; -- CANARY-4
                SELECT 'TEST-3';
                """,
                3);
    }

    @ParameterizedTest
    @ValueSource(strings = {"test.yml", "test.yaml", "test.sh", "test.toml"})
    void yamlAndShell(String path) {
        assertOnlyCommentsGo(
                path,
                """
                # CANARY-1
                a: TEST-1 # CANARY-2
                  # CANARY-3 '
                b: "TEST-2 # TEST-3" # CANARY-4
                c: x#TEST-4
                d: 'TEST-5 # TEST-6'
                """,
                6);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "deploy/images/TEST/Dockerfile",
                "deploy/TEST.lock",
                "TEST/requirements.txt"
            })
    void dockerfileAndLockFile(String path) {
        assertOnlyCommentsGo(
                path,
                """
                # CANARY-1
                FROM TEST-1
                  # CANARY-2
                RUN echo TEST-2 # TEST-3
                """,
                3);
    }

    @Test
    void markdown() {
        assertOnlyCommentsGo(
                "TEST.md",
                """
                # TEST-1
                <!-- CANARY-1
                CANARY-2 --> TEST-2
                """,
                2);
    }

    @Test
    void anUnknownKindOfFileStaysAsItIs() {
        String text = "# TEST-1 // TEST-2\n";

        assertEquals(text, Comments.remove("TEST.txt", text));
    }

    /** The symbol in the sample needs two characters in Java. */
    @Test
    void javaWithoutTextsKeepsEachPlace() {
        String text = "a(\"CANARY-1 \\uD83D\\uDCC4\", 'C', 0); // CANARY-2 \uD83D\uDCC4\nb();";

        String code = Comments.removeWithTexts(text);

        assertFalse(code.contains("C"), code);
        assertEquals(text.length(), code.length());
        assertEquals(text.indexOf(", 0);"), code.indexOf(", 0);"));
        assertEquals(text.indexOf("\nb();"), code.indexOf("\nb();"));
    }

    private static void assertOnlyCommentsGo(String path, String text, int kept) {
        assertTrue(text.contains("CANARY-"), text);

        String code = Comments.remove(path, text);

        assertFalse(code.contains("CANARY-"), code);
        for (int number = 1; number <= kept; number++) {
            assertTrue(code.contains("TEST-" + number), code);
        }
        assertEquals(lengths(text), lengths(code));
    }

    private static List<Integer> lengths(String text) {
        return text.lines().map(String::length).toList();
    }
}
