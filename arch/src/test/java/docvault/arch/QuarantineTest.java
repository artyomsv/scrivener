package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-36: e2e/quarantine.yaml takes an unstable browser test out for max 7 days, and never a test
 * of isolation, keys, lock or consent.
 */
class QuarantineTest extends ArchitectureTest {

    private static final int MAX_DAYS = 7;

    private static final String LIST = "e2e/quarantine.yaml";

    private static final String TAG = "@no-repeat";

    /** The test areas of part 10 for isolation, keys, unlock, lock and consent. */
    private static final Pattern PROTECTED_ID =
            Pattern.compile("\\bT-(?:(?:ISO|KEY|VCO|SES)-\\d+|UIX-03|JOB-07)\\b");

    private static final Pattern TEST_FILE = Pattern.compile("e2e/tests/.+\\.(?:spec|test)\\.ts");

    /** All names that Playwright takes. ESLint and the 10 runs know only those of TEST_FILE. */
    private static final Pattern ANY_TEST_FILE =
            Pattern.compile("e2e/tests/.+\\.(?:spec|test)\\.[cm]?[jt]sx?");

    private static final Pattern ISSUE = Pattern.compile("[\\w.-]+/[\\w.-]+#[1-9]\\d*");

    private static final String SAMPLE = "e2e/tests/TestSample.spec.ts";

    private static final String ENTRY =
            """
            - file: tests/TestSample.spec.ts
              title: TEST page
              issue: owner/repo#1
              reason: TEST-reason
              until: TEST-date
            """;

    @Override
    Rule rule() {
        LocalDate today = Repository.today();
        return new Rule(
                "T-ARC-36",
                QuarantineTest::check,
                List.of(
                        new PlantedFault(LIST, entry(today.minusDays(1))),
                        new PlantedFault(LIST, entry(today.plusDays(MAX_DAYS + 1))),
                        new PlantedFault(LIST, entry(today).replace("owner/repo#1", "TEST")),
                        new PlantedFault(SAMPLE, "test(\"T-ISO-01 TEST\", TEST);\n"),
                        new PlantedFault(SAMPLE + "x", "test(\"TEST\", TEST);\n")),
                List.of());
    }

    private static String entry(LocalDate until) {
        return ENTRY.replace("TEST-date", until.toString());
    }

    @Test
    void anEntryIsGoodFromTheFirstToTheLastDay() {
        LocalDate today = Repository.today();

        assertEquals(List.of(), findings(entry(today)));
        assertEquals(List.of(), findings(entry(today.plusDays(MAX_DAYS))));
        assertEquals(List.of(), findings("# TEST\n[]\n"));
    }

    @Test
    void eachWrongValueIsFound() {
        LocalDate today = Repository.today();
        String good = entry(today);

        assertFinding("ended on " + today.minusDays(1), entry(today.minusDays(1)));
        assertFinding("ends in more than 7 days", entry(today.plusDays(MAX_DAYS + 1)));
        assertFinding("until is no date", good.replace(today.toString(), "1970-13-01"));
        assertFinding("no issue in the form owner/repo#N", good.replace("owner/repo#1", "#1"));
        assertFinding("no reason", good.replace("TEST-reason", "\"\""));
        assertFinding("there is no such file", good.replace("Sample", "Other"));
        assertFinding("the file has no test with this title", good.replace("page", "other"));
        assertFinding("a second entry", good + good);
    }

    @Test
    void anotherFormIsFound() {
        String good = entry(Repository.today());

        assertFinding("not in the form", good.replaceFirst(" {2}issue.*\n", ""));
        assertFinding("not in the form", good + "  other: TEST\n");
        assertFinding("not in the form", "TEST: 1\n");
    }

    @Test
    void aTitleThatAlsoFitsAnotherTestIsFound() {
        String tests = "test(\"TEST page\", TEST);\ntest(\"other TEST page\", TEST);\n";

        assertEquals(
                List.of("TEST page: another title in the file ends with these words"),
                findings(entry(Repository.today()), tests));
    }

    @Test
    void aTitleOfTwoTestsIsFound() {
        String tests = "test(\"TEST page\", TEST);\n".repeat(2);

        assertEquals(
                List.of("TEST page: the file has this title more than once"),
                findings(entry(Repository.today()), tests));
    }

    @Test
    void aTestFileWithAnotherEndIsFound() {
        for (String end : List.of("spec.tsx", "test.js", "spec.mts", "test.cjs")) {
            Repository repository = Repository.empty().with("e2e/tests/a/Test." + end, "");
            assertEquals(1, check(repository).size(), end);
        }
        assertEquals(List.of(), check(Repository.empty().with("e2e/tests/a/sample.ts", "")));
    }

    @Test
    void aProtectedTestIsNeverInQuarantine() {
        String entry = entry(Repository.today());
        String refused = "TEST page: the file has the tag @no-repeat";

        assertEquals(
                List.of(refused),
                findings(entry, "test(\"TEST page\", { tag: \"@no-repeat\" }, TEST);\n"));
        for (String id : List.of("T-ISO-01", "T-KEY-02", "T-VCO-02", "T-SES-03", "T-UIX-03")) {
            assertEquals(List.of(id), untagged("test(\"" + id + " TEST\", TEST);\n"));
        }
        assertEquals(List.of("T-JOB-07"), untagged("// T-JOB-07\n"));
        assertEquals(List.of(), untagged("test(\"T-UIX-01 T-JOB-01 TEST\", TEST);\n"));
        assertEquals(List.of(), untagged("test(\"T-ISO-01\", { tag: \"@no-repeat\" }, TEST);\n"));
    }

    /** The first protected ID, when the file does not have the tag. */
    private static List<String> untagged(String tests) {
        return findings("[]\n", tests).stream().map(text -> text.split(" ", 2)[0]).toList();
    }

    private static void assertFinding(String text, String list) {
        List<String> findings = findings(list);
        assertEquals(1, findings.size(), findings::toString);
        assertEquals(text, findings.getFirst().replaceFirst("^.*: (?=" + text + ")", ""));
    }

    private static List<String> findings(String list) {
        return findings(list, "test(\"TEST page\", TEST);\n");
    }

    private static List<String> findings(String list, String tests) {
        Repository repository = Repository.empty().with(LIST, list).with(SAMPLE, tests);
        return check(repository).stream().map(Finding::text).toList();
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.paths()) {
            if (TEST_FILE.matcher(path).matches()) {
                findings.addAll(missingTag(path, repository.text(path)));
            } else if (ANY_TEST_FILE.matcher(path).matches()) {
                findings.add(new Finding(path, 1, "a test file ends with .spec.ts or .test.ts"));
            }
        }
        if (!repository.has(LIST)) {
            return findings;
        }
        String text = repository.text(LIST);
        Set<String> seen = new HashSet<>();
        for (QuarantineEntry entry : QuarantineEntry.read(text)) {
            String fault = faultOf(entry, repository);
            if (fault.isEmpty() && !seen.add(entry.file() + " " + entry.title())) {
                fault = "a second entry";
            }
            if (!fault.isEmpty()) {
                findings.add(new Finding(LIST, entry.line(), entry.title() + ": " + fault));
            }
        }
        QuarantineEntry.wrongLine(text)
                .ifPresent(line -> findings.add(new Finding(LIST, line, "not in the form")));
        return findings;
    }

    private static List<Finding> missingTag(String path, String text) {
        if (text.contains(TAG)) {
            return List.of();
        }
        Matcher id = PROTECTED_ID.matcher(text);
        return id.find()
                ? List.of(Finding.at(path, text, id.start(), id.group() + " needs " + TAG))
                : List.of();
    }

    private static String faultOf(QuarantineEntry entry, Repository repository) {
        String path = "e2e/" + entry.file();
        if (!repository.has(path) || !TEST_FILE.matcher(path).matches()) {
            return "there is no such file";
        }
        String tests = repository.text(path);
        if (tests.contains(TAG)) {
            return "the file has the tag " + TAG;
        }
        String title = "\"" + entry.title() + "\"";
        if (!tests.contains(title)) {
            return "the file has no test with this title";
        }
        if (tests.indexOf(title) != tests.lastIndexOf(title)) {
            return "the file has this title more than once";
        }
        if (tests.contains(" " + entry.title() + "\"")) {
            return "another title in the file ends with these words";
        }
        if (!ISSUE.matcher(entry.issue()).matches()) {
            return "no issue in the form owner/repo#N";
        }
        return entry.reason().isBlank() ? "no reason" : faultOfDate(entry.until());
    }

    private static String faultOfDate(String until) {
        try {
            LocalDate end = LocalDate.parse(until);
            LocalDate today = Repository.today();
            if (end.isBefore(today)) {
                return "ended on " + end;
            }
            boolean late = end.isAfter(today.plusDays(MAX_DAYS));
            return late ? "ends in more than " + MAX_DAYS + " days" : "";
        } catch (DateTimeParseException e) {
            return "until is no date";
        }
    }
}
