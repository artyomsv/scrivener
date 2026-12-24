package docvault.pack.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The types are those of README, section 16. A missing, extra or changed part makes it red. */
class SpecificationTest {

    private static final Pattern RECORD =
            Pattern.compile("public record (\\w+)\\((.*?)\\) \\{ \\}");
    private static final Pattern ENUM = Pattern.compile("public enum (\\w+) \\{ (.*?) \\}");
    private static final Pattern METHOD =
            Pattern.compile("(default )?([\\w<>]+ \\w+)\\(([^)]*)\\)(?:;| \\{)");
    private static final Pattern CODE = Pattern.compile("`([^`]+)`");

    private static String readme;

    @BeforeAll
    static void readTheSpecification() throws IOException {
        readme = Files.readString(Path.of("..", "docs", "spec", "README.md"));
    }

    @Test
    void theTypesAreThoseOfTheSpecification() throws IOException {
        assertEquals(typesOf(readme), typesOfTheModule());
    }

    @Test
    void aChangeInTheSpecificationIsFound() throws IOException {
        for (String part :
                Set.of(
                        "Optional<Integer> row",
                        "boolean keyAmount, ",
                        "NOT_NEEDED }",
                        "    PackInfo info();\n",
                        "default Optional<StatementImportDef>",
                        "public record SplitDef(")) {
            assertTrue(readme.contains(part), part);
            String changed = readme.replace(part, part.replaceFirst("\\w+", "Test"));

            assertNotEquals(typesOf(changed), typesOfTheModule(), part);
        }
    }

    @Test
    void theFixedWordsAreThoseOfTheSpecification() {
        assertEquals(
                PersonFact.ROLES,
                codesOfLine("| Role of a person in the household |", "household"));
        assertEquals(Finding.KINDS, codesOfLine("1. All IDs of a pack start with", "Finding.kind"));
    }

    /** The codes in the one line with this start, after this word. */
    private static Set<String> codesOfLine(String start, String word) {
        String line =
                readme.lines().filter(text -> text.startsWith(start)).findFirst().orElseThrow();
        return CODE.matcher(line.substring(line.indexOf(word) + word.length() + 1))
                .results()
                .map((MatchResult found) -> found.group(1))
                .collect(Collectors.toSet());
    }

    /** Name of each type, with its parts in one text. */
    private static Map<String, String> typesOf(String text) {
        String section = text.substring(text.indexOf("\n## 16. Core and pack\n"));
        int start = section.indexOf("```java\n");
        String code =
                section.substring(start, section.indexOf("\n```\n", start))
                        .replaceAll("//.*", "")
                        .replaceAll("\\s+", " ");
        Map<String, String> types = new TreeMap<>();
        for (Pattern pattern : Set.of(RECORD, ENUM)) {
            Matcher type = pattern.matcher(code);
            while (type.find()) {
                types.put(type.group(1), type.group(2));
            }
        }
        String pack =
                code.substring(code.indexOf("public interface Pack {"), code.indexOf("} public "));
        Set<String> methods = new TreeSet<>();
        Matcher method = METHOD.matcher(pack);
        while (method.find()) {
            String parameters = method.group(3).replaceAll(" \\w+(?=,|$)", "");
            String form = method.group(1) == null ? "" : method.group(1);
            methods.add(form + method.group(2) + "(" + parameters + ")");
        }
        types.put("Pack", methods.toString());
        return types;
    }

    private static Map<String, String> typesOfTheModule() throws IOException {
        Map<String, String> types = new TreeMap<>();
        for (Class<?> type : PublicTypes.all()) {
            types.put(type.getSimpleName(), partsOf(type));
        }
        return types;
    }

    private static String partsOf(Class<?> type) {
        if (type.isRecord()) {
            return Stream.of(type.getRecordComponents())
                    .map(part -> name(part.getGenericType()) + " " + part.getName())
                    .collect(Collectors.joining(", "));
        }
        if (type.isEnum()) {
            return Stream.of(type.getEnumConstants())
                    .map(Object::toString)
                    .collect(Collectors.joining(", "));
        }
        return Stream.of(type.getDeclaredMethods())
                .filter(method -> !method.isSynthetic())
                .map(SpecificationTest::form)
                .collect(Collectors.toCollection(TreeSet::new))
                .toString();
    }

    private static String form(Method method) {
        String parameters =
                Arrays.stream(method.getGenericParameterTypes())
                        .map(SpecificationTest::name)
                        .collect(Collectors.joining(", "));
        return (method.isDefault() ? "default " : "")
                + name(method.getGenericReturnType())
                + " "
                + method.getName()
                + "("
                + parameters
                + ")";
    }

    /** The name of the type without packages. */
    private static String name(Type type) {
        return type.getTypeName().replaceAll("\\w+\\.", "");
    }
}
