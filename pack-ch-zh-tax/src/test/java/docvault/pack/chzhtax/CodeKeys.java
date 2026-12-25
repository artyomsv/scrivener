package docvault.pack.chzhtax;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The text keys of the notes and steps that the rules write into a guide, read from their code. */
final class CodeKeys {

    private static final Path FOLDER =
            Path.of("src", "main", "java", "docvault", "pack", "chzhtax", "rules");

    private static final Pattern FULL = Pattern.compile("\"(ch-zh-tax\\.(?:note|step)\\.\\w+)\"");

    private static final Pattern STEP = Pattern.compile("\\b(?:step|add)\\(\\s*\"(\\w+)\"");

    /** A step whose name is no text at this place, so nobody can read its key here. */
    private static final Pattern NAMED =
            Pattern.compile("\\b(?:step|steps\\.add)\\(\\s*(?!String )[^\"(),;?]+[,?]");

    /** The steps with the name of an own entry. */
    private static final Map<String, Set<String>> KNOWN =
            Map.of(
                    "MealCosts.java",
                    Set.of("ch-zh-tax.step.meal_days", "ch-zh-tax.step.shift_days"));

    private CodeKeys() {}

    static Set<String> read() throws IOException {
        try (Stream<Path> files = Files.list(FOLDER)) {
            return parse(
                    files.collect(
                            Collectors.toMap(
                                    file -> file.getFileName().toString(), CodeKeys::text)));
        }
    }

    static Set<String> parse(Map<String, String> files) {
        return files.entrySet().stream()
                .flatMap(file -> keys(file.getKey(), file.getValue()))
                .collect(Collectors.toUnmodifiableSet());
    }

    /** What the guide would show as a bare key. */
    static List<String> withoutText(Set<String> keys, Set<String> texts) {
        return keys.stream().filter(key -> !texts.contains(key)).sorted().toList();
    }

    private static Stream<String> keys(String name, String code) {
        Set<String> known = KNOWN.getOrDefault(name, Set.of());
        if (known.isEmpty() && NAMED.matcher(code).find()) {
            throw new IllegalStateException(name + " has a step without a readable key");
        }
        return Stream.of(
                        known.stream(),
                        FULL.matcher(code).results().map(found -> found.group(1)),
                        STEP.matcher(code)
                                .results()
                                .map(found -> "ch-zh-tax.step." + found.group(1)))
                .flatMap(Function.identity());
    }

    private static String text(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
