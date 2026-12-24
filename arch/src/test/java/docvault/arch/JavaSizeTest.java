package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.JavaFile.Part;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** T-ARC-32: a class has max 300 lines and a method max 40 lines. Both limits are targets (T). */
class JavaSizeTest extends ArchitectureTest {

    private static final int MAX_CLASS = 300;
    private static final int MAX_METHOD = 40;

    private static final String PATH = "TEST-module/src/main/java/docvault/test/A.java";

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-32",
                JavaSizeTest::check,
                List.of(
                        new PlantedFault(PATH, classOf(MAX_CLASS + 1)),
                        new PlantedFault(PATH, methodOf(MAX_METHOD + 1))),
                List.of());
    }

    private static String classOf(int lines) {
        return "class A {\n" + "    int a;\n".repeat(lines - 2) + "}\n";
    }

    private static String methodOf(int lines) {
        return "class A {\n    void a() {\n" + "        a();\n".repeat(lines - 2) + "    }\n}\n";
    }

    @Test
    void theLastPermittedLineIsNoFault() {
        Repository repository =
                Repository.empty()
                        .with("TEST-module/A.java", "/**\n * A.\n */\n" + classOf(MAX_CLASS))
                        .with("TEST-module/B.java", methodOf(MAX_METHOD));

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.pathsEndingWith(".java")) {
            JavaFile file = JavaFile.read(repository.text(path));
            for (Part type : file.types()) {
                addTooLong(findings, path, file, type, "class", MAX_CLASS);
            }
            for (Part method : file.methods()) {
                addTooLong(findings, path, file, method, "method", MAX_METHOD);
            }
        }
        return findings;
    }

    private static void addTooLong(
            List<Finding> findings, String path, JavaFile file, Part part, String kind, int max) {
        int lines = file.lines(part);
        if (lines > max) {
            String text = "%s %s has %d lines, the limit is %d";
            String name = part.head().name();
            findings.add(
                    new Finding(
                            path, file.firstLine(part), text.formatted(kind, name, lines, max)));
        }
    }
}
