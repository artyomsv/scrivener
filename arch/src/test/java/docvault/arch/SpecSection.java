package docvault.arch;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** A section of a Markdown file, with all sections below it. */
record SpecSection(int firstLine, List<String> lines) {

    /** A row of a table. The names of the columns and the line below them are no row. */
    record Row(int line, List<String> cells) {}

    private static final Pattern CODE = Pattern.compile("`([^`]+)`");

    private static final Pattern RULER = Pattern.compile("\\|(?:\\s*:?-+:?\\s*\\|)+\\s*");

    /** Stops when the heading is gone, because a rule without its list finds no fault. */
    static SpecSection of(Repository repository, String path, String heading) {
        List<String> lines = repository.text(path).lines().toList();
        int start = 0;
        while (start < lines.size() && !lines.get(start).startsWith(heading)) {
            start++;
        }
        if (start == lines.size()) {
            throw new IllegalStateException(path + " has no section " + heading);
        }
        Pattern next = Pattern.compile("#{1," + heading.indexOf(' ') + "} .*");
        int end = start + 1;
        while (end < lines.size() && !next.matcher(lines.get(end)).matches()) {
            end++;
        }
        return new SpecSection(start + 1, lines.subList(start, end));
    }

    /** The rows of all tables. */
    List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            boolean names = index + 1 < lines.size() && isRuler(lines.get(index + 1));
            if (lines.get(index).startsWith("|") && !names && !isRuler(lines.get(index))) {
                rows.add(new Row(firstLine + index, cells(lines.get(index))));
            }
        }
        return rows;
    }

    /** All texts between two backticks. */
    static List<String> codes(String text) {
        return CODE.matcher(text).results().map((MatchResult found) -> found.group(1)).toList();
    }

    private static boolean isRuler(String line) {
        return RULER.matcher(line).matches();
    }

    private static List<String> cells(String row) {
        List<String> cells = Stream.of(row.strip().split("\\|", -1)).map(String::strip).toList();
        return cells.subList(1, cells.size() - 1);
    }
}
