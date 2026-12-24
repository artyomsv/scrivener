package docvault.job.contract;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Reads the tables of the specification. Gradle starts the tests in the folder of the module. */
final class SpecTable {

    private static final Path FOLDER = Path.of("..", "docs", "spec");
    private static final Pattern CODE = Pattern.compile("`([^`]+)`");

    private SpecTable() {}

    static String read(String file) throws IOException {
        return Files.readString(FOLDER.resolve(file));
    }

    /** The cells of the first table after this heading whose header starts with this text. */
    static List<List<String>> rows(String text, String heading, String header) {
        List<String> section =
                text.lines()
                        .dropWhile(line -> !line.equals(heading))
                        .skip(1)
                        .takeWhile(line -> !line.startsWith("#"))
                        .dropWhile(line -> !line.startsWith(header))
                        .takeWhile(line -> line.startsWith("|"))
                        .toList();
        if (section.size() < 3) {
            throw new IllegalStateException("No table \"" + header + "\" in " + heading);
        }
        return section.stream().skip(2).map(SpecTable::cells).toList();
    }

    /** All texts between two backticks. */
    static List<String> codes(String text) {
        return CODE.matcher(text).results().map((MatchResult found) -> found.group(1)).toList();
    }

    private static List<String> cells(String row) {
        List<String> cells = new ArrayList<>(Stream.of(row.split("\\|", -1)).toList());
        cells.removeFirst();
        cells.removeLast();
        return cells.stream().map(String::strip).toList();
    }
}
