package docvault.arch;

import docvault.arch.SpecSection.Row;
import docvault.arch.TestMarks.Mark;
import docvault.arch.TestMarks.TestFile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** The trace from each requirement to its tests (part 10, section 21), and what is wrong in it. */
final class Trace {

    static final String FUNCTIONAL = "docs/requirements-functional.md";
    static final String NON_FUNCTIONAL = "docs/requirements-non-functional.md";
    static final String PART = "docs/spec/10-testing-and-quality.md";

    /** Tests that nobody has written yet. Lines only go away. */
    static final String OPEN = "arch/src/test/resources/open-tests.txt";

    private static final Pattern REQUIREMENT = Pattern.compile("N?FR-\\d+");

    private static final Pattern FIRST_CELL = Pattern.compile("^\\| (\\S+) \\|");

    private static final Pattern RANGE =
            Pattern.compile("(T-[A-Z][A-Z0-9]{2}-)(\\d{2}) to \\1(\\d{2})");

    private static final Pattern NO_TEST = Pattern.compile("\\b(?:later|document)\\b");

    private static final String PLACE = "part 10, section 21";

    /** The row of one requirement. */
    private record Line(int number, String cell, Set<String> tests) {}

    private final Repository repository;
    private final Map<String, Line> lines = new TreeMap<>();
    private final List<TestFile> files;
    private final Set<String> written;
    private final Set<String> byHand;
    private final List<Finding> findings = new ArrayList<>();

    private Trace(Repository repository) {
        this.repository = repository;
        this.files = TestMarks.read(repository);
        this.written =
                files.stream().flatMap(file -> file.tests().stream()).collect(Collectors.toSet());
        this.byHand =
                SpecSection.of(repository, PART, "## 18. Tests by hand").rows().stream()
                        .map(row -> row.cells().getFirst())
                        .collect(Collectors.toSet());
        for (Row row : SpecSection.of(repository, PART, "## 21. Trace").rows()) {
            if (REQUIREMENT.matcher(row.cells().getFirst()).matches()) {
                String cell = row.cells().getLast();
                lines.put(row.cells().getFirst(), new Line(row.line(), cell, testsIn(cell)));
            }
        }
    }

    static List<Finding> check(Repository repository) {
        Trace trace = new Trace(repository);
        trace.compareRequirements();
        trace.compareTests(trace.openTests());
        trace.files.forEach(trace::compareMarks);
        return trace.findings;
    }

    /** All IDs of a cell. "T-TST-01 to T-TST-03" are three tests. */
    private static Set<String> testsIn(String cell) {
        Set<String> tests = new TreeSet<>(TestMarks.idsIn(cell));
        Matcher range = RANGE.matcher(cell);
        while (range.find()) {
            int last = Integer.parseInt(range.group(3));
            for (int number = Integer.parseInt(range.group(2)); number <= last; number++) {
                tests.add(range.group(1) + (number < 10 ? "0" : "") + number);
            }
        }
        return tests;
    }

    private void compareRequirements() {
        Set<String> requirements = new HashSet<>();
        for (String path : List.of(FUNCTIONAL, NON_FUNCTIONAL)) {
            List<String> text = repository.text(path).lines().toList();
            for (int index = 0; index < text.size(); index++) {
                Matcher cell = FIRST_CELL.matcher(text.get(index));
                if (cell.find() && REQUIREMENT.matcher(cell.group(1)).matches()) {
                    requirements.add(cell.group(1));
                    if (!lines.containsKey(cell.group(1))) {
                        add(path, index + 1, cell.group(1) + " has no row in " + PLACE);
                    }
                }
            }
        }
        lines.forEach((id, line) -> {
            if (!requirements.contains(id)) {
                add(PART, line.number(), id + " is no requirement");
            }
            if (line.tests().isEmpty() && !NO_TEST.matcher(line.cell()).find()) {
                String text = " names no test, and does not say later or document";
                add(PART, line.number(), id + text);
            }
        });
    }

    /** Reads the list and reports each entry that must go. */
    private Set<String> openTests() {
        Set<String> traced = new HashSet<>();
        lines.values().forEach(line -> traced.addAll(line.tests()));
        Set<String> open = new HashSet<>();
        List<String> text = repository.text(OPEN).lines().map(String::strip).toList();
        for (int index = 0; index < text.size(); index++) {
            String id = text.get(index);
            if (id.isEmpty() || id.startsWith("#")) {
                continue;
            }
            open.add(id);
            if (written.contains(id)) {
                add(OPEN, index + 1, id + " is written, so it leaves this list");
            } else if (byHand.contains(id)) {
                add(OPEN, index + 1, id + " is done by hand, so it leaves this list");
            } else if (!traced.contains(id)) {
                add(OPEN, index + 1, id + " is in no row of " + PLACE);
            }
        }
        return open;
    }

    private void compareTests(Set<String> open) {
        lines.forEach((requirement, line) -> {
            Set<String> missing = new TreeSet<>(line.tests());
            missing.removeAll(written);
            missing.removeAll(byHand);
            missing.removeAll(open);
            for (String id : missing) {
                String text = " is not written and is not in the list of open tests";
                add(PART, line.number(), id + " of " + requirement + text);
            }
        });
    }

    private void compareMarks(TestFile file) {
        for (Mark mark : file.marks()) {
            String id = mark.requirement();
            Line line = lines.get(id);
            if (id.isEmpty()) {
                add(file.path(), mark.line(), "names no requirement");
            } else if (line == null) {
                add(file.path(), mark.line(), "names " + id + ", which has no row in " + PLACE);
            } else if (!file.tests().isEmpty()
                    && Collections.disjoint(line.tests(), file.tests())) {
                String text = ", but its row in " + PLACE + " has no test of this file";
                add(file.path(), mark.line(), "names " + id + text);
            }
        }
    }

    private void add(String path, int line, String text) {
        findings.add(new Finding(path, line, text));
    }
}
