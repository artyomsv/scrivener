package docvault.arch;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The files of the repository as text. Gradle gives the root folder and the list of files, so a
 * rule cannot read a file that is no input of the Gradle task. Paths have "/" on each system.
 */
final class Repository {

    private final SortedMap<String, Supplier<String>> files;

    private Repository(SortedMap<String, Supplier<String>> files) {
        this.files = Collections.unmodifiableSortedMap(files);
    }

    static Repository empty() {
        return new Repository(new TreeMap<>());
    }

    static Repository ofThisBuild() {
        Path root = Path.of(property("docvault.arch.root"));
        SortedMap<String, Supplier<String>> files = new TreeMap<>();
        for (String path : read(Path.of(property("docvault.arch.files"))).split("\n", -1)) {
            files.put(path, () -> read(root.resolve(path)));
        }
        return new Repository(files);
    }

    /** The day of the build, an input of the Gradle task. So a result is not older than a day. */
    static LocalDate today() {
        return LocalDate.parse(property("docvault.arch.today"));
    }

    /** The same repository with one more file, or with other text in this file. */
    Repository with(String path, String text) {
        SortedMap<String, Supplier<String>> changed = new TreeMap<>(files);
        changed.put(path, () -> text);
        return new Repository(changed);
    }

    List<String> paths() {
        return List.copyOf(files.keySet());
    }

    boolean has(String path) {
        return files.containsKey(path);
    }

    /** All paths with one of these ends, for example ".java" or "/Dockerfile". */
    List<String> pathsEndingWith(String... ends) {
        return files.keySet().stream()
                .filter(path -> Stream.of(ends).anyMatch(path::endsWith))
                .toList();
    }

    String text(String path) {
        Supplier<String> text = files.get(path);
        if (text == null) {
            throw new IllegalArgumentException(path + " is not in the list of scanned files");
        }
        return text.get();
    }

    /** The text without comments. Lines keep their numbers. */
    String code(String path) {
        return Comments.remove(path, text(path));
    }

    /** Each line of code in these files in which the pattern is found. */
    List<Finding> find(Pattern pattern, List<String> paths) {
        return find(pattern, paths, this::code);
    }

    /** The same for Java files, but a text in quotes is not code. */
    List<Finding> findOutsideTexts(Pattern pattern, List<String> paths) {
        return find(pattern, paths, path -> Comments.removeWithTexts(text(path)));
    }

    private static List<Finding> find(
            Pattern pattern, List<String> paths, UnaryOperator<String> reader) {
        List<Finding> findings = new ArrayList<>();
        for (String path : paths) {
            String[] lines = reader.apply(path).split("\n", -1);
            for (int index = 0; index < lines.length; index++) {
                if (pattern.matcher(lines[index]).find()) {
                    findings.add(new Finding(path, index + 1, lines[index].strip()));
                }
            }
        }
        return findings;
    }

    private static String property(String name) {
        String value = System.getProperty(name);
        if (value == null) {
            throw new IllegalStateException(name + " is missing. Start the tests with Gradle");
        }
        return value;
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
