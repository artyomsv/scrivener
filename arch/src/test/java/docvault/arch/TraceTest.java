package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-ARC-25: each requirement has a row in the trace, and each test of the trace is written, is done
 * by hand or is in the list of open tests. So a requirement without a test is seen.
 */
class TraceTest extends ArchitectureTest {

    private static final String JAVA_TEST = "TEST-module/src/test/java/docvault/test/ATest.java";

    private static final String GOOD_ROW = "| FR-01 | M | 01 | T-TST-01 to T-TST-03, T-MAN-01 |";

    private static final String OTHER_ROW = "| FR-02 | M | 01 | T-TST-01 to T-TST-03 |";

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-25",
                Trace::check,
                List.of(
                        added(Trace.FUNCTIONAL, "| FR-99 | TEST | M |"),
                        added(Trace.NON_FUNCTIONAL, "| NFR-99 | TEST |"),
                        added(Trace.OPEN, "T-ARC-17"),
                        new PlantedFault(JAVA_TEST, "@Covers(\"FR-99\")\nclass ATest {}\n"),
                        new PlantedFault("e2e/tests/TEST.spec.ts", "const tag = \"@NFR-99\";\n"),
                        new PlantedFault(
                                "docproc/tests/test_a.py", "@pytest.mark.covers('NFR-99')\n")),
                List.of());
    }

    private static PlantedFault added(String path, String line) {
        return new PlantedFault(path, Repository.ofThisBuild().text(path) + line + "\n");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "T-TST-01",
                "T-TST-02 (only in part)",
                "T-MAN-01",
                "T-TST-01 to T-TST-03, T-MAN-01",
                "later",
                "document (note only)"
            })
    void aGoodRowIsNoFault(String cell) {
        Repository repository =
                small("| FR-01 | M | 01 | " + cell + " |")
                        .with(Trace.FUNCTIONAL, "| FR-01 | TEST | M |\n| FR-02 | TEST | M |\n")
                        .with(Trace.PART, part("| FR-01 | M | 01 | " + cell + " |\n" + OTHER_ROW));

        assertEquals(List.of(), texts(repository));
    }

    @Test
    void aWrongTraceIsFound() {
        assertEquals(
                List.of("FR-01 has no row in part 10, section 21"),
                texts(small("| NFR-01 | 01 | T-TST-01 to T-TST-03 |")));
        assertEquals(
                List.of("FR-03 is no requirement"),
                texts(small(GOOD_ROW + "\n| FR-03 | M | 01 | later |")));
        assertEquals(
                List.of("FR-01 names no test, and does not say later or document"),
                texts(small("| FR-01 | M | 01 | - |").with(Trace.OPEN, "")));
        assertEquals(
                List.of("T-TST-04 of FR-01 is not written and is not in the list of open tests"),
                texts(small("| FR-01 | M | 01 | T-TST-01 to T-TST-04 |")));
    }

    @Test
    void theListOfOpenTestsOnlyGetsShorter() {
        String good = "# TEST\nT-TST-02\nT-TST-03\n";

        assertEquals(
                List.of("T-TST-01 is written, so it leaves this list"),
                texts(small(GOOD_ROW).with(Trace.OPEN, good + "T-TST-01\n")));
        assertEquals(
                List.of("T-MAN-01 is done by hand, so it leaves this list"),
                texts(small(GOOD_ROW).with(Trace.OPEN, good + "T-MAN-01\n")));
        assertEquals(
                List.of("T-TST-09 is in no row of part 10, section 21"),
                texts(small(GOOD_ROW).with(Trace.OPEN, good + "T-TST-09\n")));
    }

    @Test
    void aWrongMarkIsFound() {
        String test = "/** T-TST-01: a test. */\n%s\nclass ATest {}\n";

        assertEquals(List.of(), marked(test.formatted("@Covers({\"FR-01\", \"NFR-01\"})")));
        assertEquals(
                List.of("names no requirement"), marked(test.formatted("@Covers(value = NAME)")));
        assertEquals(
                List.of("names FR-99, which has no row in part 10, section 21"),
                marked(test.formatted("@Covers({\"FR-01\", \"FR-99\"})")));
        assertEquals(
                List.of("names FR-02, but its row in part 10, section 21 has no test of this file"),
                marked(test.formatted("@Covers(\"FR-02\")")));
    }

    @Test
    void aMarkOrAnIdInsideATextIsNone() {
        String test =
                """
                /** T-TST-01: a test. */
                class ATest {
                    // @Covers("FR-99")
                    String a = "@Covers('FR-99')";
                    String b = "/** T-TST-02: a planted fault. */";
                }
                """;

        assertEquals(List.of(), marked(test));
    }

    @Test
    void eachLanguageNamesItsTests() {
        Map<String, String> files =
                Map.of(
                        "sandbox-api/src/testFixtures/java/docvault/A.java",
                        "/**\n * T-TST-01 on each arm.\n */\nclass A {}\n",
                        "ui/src/a.test.tsx",
                        "describe(\"T-TST-01 values\", () => {});\n",
                        "e2e/fixtures/a.ts",
                        "// T-TST-01: no output\n",
                        "docproc/tests/test_a.py",
                        "def test_a():\n    \"\"\"T-TST-01: a test.\"\"\"\n",
                        "ci/test-a.sh",
                        "# T-TST-01: a test\n",
                        "tools/a/a.test.mjs",
                        "test('T-TST-01 a test', () => {});\n");

        files.forEach((path, text) ->
                assertEquals(
                        List.of(),
                        texts(small(GOOD_ROW).with(JAVA_TEST, "").with(path, text)),
                        path));
        assertEquals(
                List.of("T-TST-01 of FR-01 is not written and is not in the list of open tests"),
                texts(small(GOOD_ROW).with(JAVA_TEST, "// See T-TST-01\nclass ATest {}\n")));
    }

    private static List<String> marked(String test) {
        String rows = GOOD_ROW + "\n| FR-02 | M | 01 | T-TST-02 |\n| NFR-01 | 01 | T-TST-01 |";
        return texts(
                small(rows)
                        .with(Trace.FUNCTIONAL, "| FR-01 | TEST | M |\n| FR-02 | TEST | M |\n")
                        .with(Trace.NON_FUNCTIONAL, "| NFR-01 | TEST |\n")
                        .with(JAVA_TEST, test));
    }

    /** One requirement and three tests: the first is written, the other two are open. */
    private static Repository small(String rows) {
        boolean non = rows.startsWith("| NFR-01 ");
        return Repository.empty()
                .with(Trace.FUNCTIONAL, "| ID | Requirement |\n|---|---|\n| FR-01 | TEST | M |\n")
                .with(Trace.NON_FUNCTIONAL, non ? "| NFR-01 | TEST |\n" : "")
                .with(Trace.PART, part(rows))
                .with(Trace.OPEN, "T-TST-02\nT-TST-03\n")
                .with(JAVA_TEST, "/** T-TST-01: a test. */\nclass ATest {}\n");
    }

    private static String part(String rows) {
        return """
        ## 18. Tests by hand

        | ID | Test |
        |---|---|
        | T-MAN-01 | TEST |

        ## 21. Trace

        | ID | Tests |
        |---|---|
        %s

        ## 22. TEST
        """
                .formatted(rows);
    }

    private static List<String> texts(Repository repository) {
        return Trace.check(repository).stream().map(Finding::text).toList();
    }
}
