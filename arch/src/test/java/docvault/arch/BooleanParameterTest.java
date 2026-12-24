package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.JavaFile.Part;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-33: no boolean parameter switches a mode in a public method, because nobody can read
 * "save(true)". A text rule cannot see what the value does. So each boolean parameter is a finding,
 * and one that is only a value gets an exception with a reason.
 */
@Covers("NFR-62")
class BooleanParameterTest extends ArchitectureTest {

    private static final Pattern BOOLEAN =
            Pattern.compile("\\b(?:boolean|Boolean)\\b(?:\\s*\\.\\.\\.)?\\s+\\w+");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-33",
                BooleanParameterTest::check,
                List.of(
                        fault("public class A { public void a(boolean b) {} }"),
                        fault("class A { public static <T> T a(T b, final Boolean c) {} }"),
                        fault("public abstract class A { public abstract int a(boolean b); }"),
                        fault("public interface A { void a(int b, boolean c); }")),
                List.of());
    }

    private static PlantedFault fault(String code) {
        return new PlantedFault("TEST-module/src/main/java/docvault/test/A.java", code + "\n");
    }

    @Test
    void otherPlacesAreNoFault() {
        Repository repository =
                Repository.empty()
                        .with(
                                "TEST-module/A.java",
                                """
                                public record A(boolean a) implements B {
                                    public A(boolean a, int b) { this(a); }
                                    void inPackage(boolean a) {}
                                    public boolean answer(Predicate<Boolean> a) { return a; }
                                    @Override
                                    public void fromOutside(boolean a) {}
                                    interface C { private void hidden(boolean a) {} }
                                }
                                """);

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.pathsEndingWith(".java")) {
            JavaFile file = JavaFile.read(repository.text(path));
            for (Part method : file.methods()) {
                if (isOwnPublicMethod(file, method)
                        && BOOLEAN.matcher(file.parameters(method)).find()) {
                    String text = "boolean parameter in the public method " + method.head().name();
                    findings.add(new Finding(path, file.firstLine(method), text));
                }
            }
        }
        return findings;
    }

    /** With "Override" somebody else decided about the parameters. A constructor is no method. */
    private static boolean isOwnPublicMethod(JavaFile file, Part method) {
        String head = file.head(method);
        boolean isPublic =
                head.matches("(?s).*\\bpublic\\b.*")
                        || (method.head().isIn("interface")
                                && !head.matches("(?s).*\\bprivate\\b.*"));
        boolean isConstructor = method.head().name().equals(method.head().owner().name());
        return isPublic && !isConstructor && !head.contains("@Override");
    }
}
