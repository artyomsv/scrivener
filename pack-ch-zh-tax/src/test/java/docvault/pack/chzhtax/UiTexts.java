package docvault.pack.chzhtax;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** The text files of this pack in the UI. Gradle starts the tests in the folder of the module. */
public final class UiTexts {

    private static final Path FOLDER = Path.of("..", "ui", "src", "packs", "ch-zh-tax");

    private static final Pattern LINE = Pattern.compile("\"([^\"\\\\]+)\":\\s*\"([^\"\\\\]*)\",");

    /** What stays without the lines. So no text in another form is missed in silence. */
    private static final Pattern FRAME =
            Pattern.compile(
                    "/\\*\\*[^*]*\\*/\\s*"
                            + "export const (?:de|en): Record<string, string> = \\{\\s*\\};\\s*");

    private UiTexts() {}

    public static Map<String, String> read(String language) throws IOException {
        return parse(Files.readString(FOLDER.resolve(language + ".ts")));
    }

    static Map<String, String> parse(String file) {
        if (!FRAME.matcher(LINE.matcher(file).replaceAll("")).matches()) {
            throw new IllegalStateException("a line of the texts has an unknown form");
        }
        return LINE.matcher(file)
                .results()
                .collect(
                        Collectors.toMap(
                                (MatchResult line) -> line.group(1),
                                (MatchResult line) -> line.group(2)));
    }
}
