package docvault.arch;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What the test code of all languages says about itself (part 10, section 1). */
final class TestMarks {

    /** One requirement in "@Covers" or in a tag. Empty when the mark names none. */
    record Mark(String requirement, int line) {}

    /** The IDs of the tests in a file, and the requirements that it names. */
    record TestFile(String path, Set<String> tests, List<Mark> marks) {}

    private static final Pattern TEST_FILE =
            Pattern.compile(
                    "[^/]+/src/(?:test|testFixtures)/java/.+\\.java|e2e/.+\\.ts|ui/.+\\.test\\.tsx?"
                            + "|docproc/(?:.+/)?test_[^/]+\\.py|ci/test-[^/]+\\.sh"
                            + "|tools/.+\\.test\\.mjs");

    private static final String ID = "T-[A-Z][A-Z0-9]{2}-\\d{2}";

    private static final Pattern TEST_ID = Pattern.compile(ID);

    /** One ID, or a list of them. */
    private static final String IDS = "(" + ID + "(?:(?:, | and )" + ID + ")*)\\b";

    private static final String START_OF_DOC = "/\\*\\*\\s*(?:\\*\\s*)?";

    private static final Pattern NAMED_IN_JAVA = Pattern.compile(START_OF_DOC + IDS);

    /** The start of a comment or of a title. */
    private static final Pattern NAMED_IN_OTHERS =
            Pattern.compile("(?m)(?:" + START_OF_DOC + "|^[ \\t]*(?://|#)[ \\t]*|[\"'`])" + IDS);

    private static final Pattern COVERS =
            Pattern.compile("@(?:docvault\\.arch\\.)?Covers\\s*\\(([^)]*)\\)");

    private static final Pattern PYTEST =
            Pattern.compile("(?m)^[ \\t]*@pytest\\.mark\\.covers\\(([^)]*)\\)");

    private static final Pattern PLAYWRIGHT = Pattern.compile("(?<![\\w/.])@(N?FR-\\d+)\\b");

    private static final Pattern QUOTED = Pattern.compile("[\"']([^\"']*)[\"']");

    private TestMarks() {}

    static List<TestFile> read(Repository repository) {
        return repository.paths().stream()
                .filter(path -> TEST_FILE.matcher(path).matches())
                .map(path -> read(path, repository.text(path)))
                .toList();
    }

    private static TestFile read(String path, String text) {
        if (path.endsWith(".java")) {
            // A rule holds planted faults as text, and they are no marks.
            String code = Comments.removeWithTexts(text);
            return new TestFile(path, testsInJava(path, text), inBrackets(COVERS, code, text));
        }
        Set<String> tests = new TreeSet<>();
        Matcher named = NAMED_IN_OTHERS.matcher(text);
        while (named.find()) {
            tests.addAll(idsIn(named.group(1)));
        }
        List<Mark> marks =
                path.endsWith(".py") ? inBrackets(PYTEST, text, text) : playwrightTags(text);
        return new TestFile(path, tests, marks);
    }

    private static Set<String> testsInJava(String path, String text) {
        String code = Comments.remove(path, text);
        Set<String> tests = new TreeSet<>();
        Matcher named = NAMED_IN_JAVA.matcher(text);
        while (named.find()) {
            boolean comment = code.charAt(named.start()) == ' ';
            if (comment) {
                tests.addAll(idsIn(named.group(1)));
            }
        }
        return tests;
    }

    static List<String> idsIn(String text) {
        return TEST_ID.matcher(text).results().map(found -> found.group()).toList();
    }

    /** The mark is found in the code. Its content is read at the same place of the text. */
    private static List<Mark> inBrackets(Pattern pattern, String code, String text) {
        List<Mark> marks = new ArrayList<>();
        Matcher mark = pattern.matcher(code);
        while (mark.find()) {
            int line = Finding.at("", code, mark.start(), "").line();
            int before = marks.size();
            Matcher quoted = QUOTED.matcher(text.substring(mark.start(1), mark.end(1)));
            while (quoted.find()) {
                marks.add(new Mark(quoted.group(1), line));
            }
            if (marks.size() == before) {
                marks.add(new Mark("", line));
            }
        }
        return marks;
    }

    private static List<Mark> playwrightTags(String text) {
        List<Mark> marks = new ArrayList<>();
        Matcher tag = PLAYWRIGHT.matcher(text);
        while (tag.find()) {
            marks.add(new Mark(tag.group(1), Finding.at("", text, tag.start(), "").line()));
        }
        return marks;
    }
}
