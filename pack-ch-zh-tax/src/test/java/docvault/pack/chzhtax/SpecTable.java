package docvault.pack.chzhtax;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** The tables of docs/spec/07. Gradle starts the tests in the folder of the module. */
public final class SpecTable {

    static final Path FILE = Path.of("..", "docs", "spec", "07-tax-pack-zurich.md");

    private static final Pattern CODE = Pattern.compile("`([^`]+)`");

    private SpecTable() {}

    public static String read() throws IOException {
        return Files.readString(FILE);
    }

    /** The cells of each row that starts with a code and has this many cells. */
    public static List<List<String>> rows(String text, String from, String to, int cells) {
        int start = text.indexOf("\n" + from);
        int end = text.indexOf("\n" + to, start);
        if (start < 0 || end < 0) {
            throw new IllegalStateException("no section from " + from + " to " + to);
        }
        return text.substring(start, end)
                .lines()
                .filter(line -> line.startsWith("| `"))
                .map(line -> cells(line))
                .filter(row -> row.size() == cells)
                .toList();
    }

    /** The first text is empty, because a row starts with its bar. */
    private static List<String> cells(String line) {
        return Stream.of(line.split("\\|")).skip(1).map(String::strip).toList();
    }

    /** The topics that the pack does not support. Section 5 has them in one sentence. */
    static List<String> topics() throws IOException {
        String sentence =
                read().lines()
                        .filter(line -> line.startsWith("`unsupported_tax_paper` has one field"))
                        .findFirst()
                        .orElseThrow();
        return codes(sentence).stream().filter(code -> code.matches("[A-Z_]+")).toList();
    }

    public static List<String> codes(String cell) {
        return CODE.matcher(cell).results().map((MatchResult found) -> found.group(1)).toList();
    }

    public static String code(String cell) {
        return codes(cell).getFirst();
    }
}
