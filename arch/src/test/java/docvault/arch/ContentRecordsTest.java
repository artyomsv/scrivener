package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.JavaFile.Part;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-13: a record with content has its own toString() with only IDs and sizes, because the one
 * from Java shows each value, and it is easily written to a log. The line "// holds content" before
 * the record marks it. An annotation would need a module that all others may use, and there is
 * none.
 */
@Covers("NFR-62")
class ContentRecordsTest extends ArchitectureTest {

    private static final Pattern MARKER = Pattern.compile("(?m)^\\s*// holds content$");

    /** Also a marker with a small mistake, which would else protect nothing in silence. */
    private static final Pattern ANY_MARKER =
            Pattern.compile("(?i)//[ \\t]*holds?[ \\t]+content\\b");

    /** IDs, and numbers that say by their name that they are an ID or a size. */
    private static final Pattern HARMLESS =
            Pattern.compile(
                    "(?s)(?:UUID|\\w*Id)\\s+\\w+"
                            + "|(?:int|long)\\s+(?:\\w*(?:Id|Version|Epoch|Count|Size|Length|Bytes)"
                            + "|id|version|epoch|count|size|length|bytes)");

    private static final String FIELDS = "(UUID id, int version, String text, List<String> pages)";

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-13",
                ContentRecordsTest::check,
                List.of(
                        fault("// holds content\nrecord A" + FIELDS + " {}"),
                        fault("// holds content\n@Test\npublic record A" + FIELDS + " {}"),
                        fault(record("return \"A[\" + text + \"]\";")),
                        fault(record("return \"A[\" + this.text() + \"]\";")),
                        fault(record("return \"A[\" + pages.getFirst() + \"]\";")),
                        fault(
                                "// holds content\nrecord A(long cents) {\n"
                                        + method("\"\" + cents")),
                        fault("record A" + FIELDS + " {\n// holds content\n}"),
                        fault("//Holds content.\nrecord A" + FIELDS + " {}"),
                        fault(
                                "// holds content\nrecord A"
                                        + FIELDS
                                        + " { record B() {\n"
                                        + method("\"B\"")
                                        + "}")),
                List.of());
    }

    private static PlantedFault fault(String code) {
        return new PlantedFault("TEST-module/src/main/java/docvault/test/A.java", code + "\n");
    }

    private static String record(String statement) {
        return "// holds content\nrecord A"
                + FIELDS
                + " {\n@Override\npublic String toString() { "
                + statement
                + " }\n}";
    }

    /** The end of a record with this answer. */
    private static String method(String answer) {
        return "@Override\npublic String toString() { return " + answer + "; }\n}";
    }

    @Test
    void idsAndSizesAreNoFault() {
        String path = "TEST-module/src/main/java/docvault/test/";
        String good =
                "return \"A[text \" + id + version + text.length() + this.pages().size() + \"]\";";
        Repository repository =
                Repository.empty()
                        .with(path + "A.java", "/** A sample. */\n" + record(good))
                        .with(path + "B.java", "record B" + FIELDS + " {}\n")
                        .with(
                                "TEST-module/src/test/java/C.java",
                                "// holds content\nrecord C() {}");

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.pathsEndingWith(".java")) {
            if (path.contains("/src/main/java/")) {
                findings.addAll(checkFile(path, repository.text(path)));
            }
        }
        return findings;
    }

    private static List<Finding> checkFile(String path, String text) {
        long markers = ANY_MARKER.matcher(text).results().count();
        if (markers == 0) {
            return List.of();
        }
        JavaFile file = JavaFile.read(text);
        List<Finding> findings = new ArrayList<>();
        long marked = 0;
        for (Part type : file.types()) {
            if (type.head().word().equals("record")
                    && MARKER.matcher(file.headWithComments(type)).find()) {
                marked++;
                String fault = faultOf(file, type);
                if (!fault.isEmpty()) {
                    findings.add(new Finding(path, file.firstLine(type), fault));
                }
            }
        }
        if (marked != markers) {
            findings.add(new Finding(path, 1, "a \"holds content\" line in a wrong form or place"));
        }
        return List.copyOf(findings);
    }

    private static String faultOf(JavaFile file, Part type) {
        String name = type.head().name();
        Optional<Part> method =
                file.methods().stream()
                        .filter(part -> type.head().equals(part.head().owner()))
                        .filter(part -> part.head().name().equals("toString"))
                        .filter(part -> file.parameters(part).isBlank())
                        .findFirst();
        if (method.isEmpty()) {
            return name + " holds content and has no own toString()";
        }
        for (String field : fields(file.parameters(type))) {
            String fieldName = field.substring(field.lastIndexOf(' ') + 1);
            Pattern shown =
                    Pattern.compile(
                            "\\b"
                                    + fieldName
                                    + "\\b(?!\\s*(?:\\(\\s*\\)\\s*)?\\.\\s*(?:length|size)\\b)");
            if (!HARMLESS.matcher(field).matches()
                    && shown.matcher(file.body(method.get())).find()) {
                return name + ".toString() shows " + fieldName + ", which is no ID and no size";
            }
        }
        return "";
    }

    /** Type and name of each value. A comma inside of "<>" or "()" does not divide two values. */
    private static List<String> fields(String parameters) {
        List<String> fields = new ArrayList<>();
        int open = 0;
        int start = 0;
        for (int at = 0; at <= parameters.length(); at++) {
            char sign = at < parameters.length() ? parameters.charAt(at) : ',';
            if (sign == '<' || sign == '(') {
                open++;
            } else if (sign == '>' || sign == ')') {
                open--;
            } else if (sign == ',' && open == 0) {
                String field =
                        parameters.substring(start, at).replaceAll("@[\\w.]+(\\(.*?\\))?", "");
                if (!field.isBlank()) {
                    fields.add(field.replaceAll("\\s+", " ").strip());
                }
                start = at + 1;
            }
        }
        return fields;
    }
}
