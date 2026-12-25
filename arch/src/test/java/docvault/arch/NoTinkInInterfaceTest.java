package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.JavaFile.Head;
import docvault.arch.JavaFile.Part;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-38: no public method, type or field of vault-crypto names a Tink type (part 01, section 3,
 * rule 1). So another module never needs Tink, and the library can change in one place. A public
 * method counts also in a type that is not public.
 */
@Covers("NFR-06")
class NoTinkInInterfaceTest extends ArchitectureTest {

    private static final String TINK = "com.google.crypto.tink";

    /** Not "import static", which brings a method or a constant and no type. */
    private static final Pattern IMPORT =
            Pattern.compile(
                    "\\bimport\\s+" + Pattern.quote(TINK) + "\\.(?:\\w+\\.)*([\\w*]+)\\s*;");

    /** An annotation is not taken and not given. Tink has some of them for its strict methods. */
    private static final Pattern ANNOTATION =
            Pattern.compile("@(?!interface\\b)[\\w.]+(?:\\s*\\([^()]*\\))?");

    private static final Pattern PUBLIC = Pattern.compile("\\b(?:public|protected)\\b");

    private static final Pattern PUBLIC_FIELD =
            Pattern.compile("\\b(?:public|protected)\\s[^;{}()=]*[=;]");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-38",
                NoTinkInInterfaceTest::check,
                List.of(
                        fault("public Aead a() { return null; }"),
                        fault("public void a(int b, Aead c) {}"),
                        fault("protected Optional<Aead> a() { return null; }"),
                        fault("public A(Aead a) {}"),
                        fault("public static final Aead B = null;"),
                        fault("public record B(Aead c) {}"),
                        fault("public interface B { Aead c(); }"),
                        fault("public " + TINK + ".KeysetHandle a() { return null; }"),
                        fault("@Deprecated\npublic void a(\n        Aead b) {}"),
                        new PlantedFault(
                                path("A"),
                                "import "
                                        + TINK
                                        + ".aead.AesGcmParameters;\n"
                                        + "class A { public AesGcmParameters.Variant a; }\n"),
                        new PlantedFault(path("A"), "import " + TINK + ".*;\nclass A {}\n"),
                        new PlantedFault(
                                path("A"),
                                "import " + TINK + ".Aead;\nclass A { public Aead b; }\n"),
                        fault("public static class B implements Aead {}")),
                List.of());
    }

    private static PlantedFault fault(String member) {
        String code = "import " + TINK + ".Aead;\npublic class A {\n" + member + "\n}\n";
        return new PlantedFault(path("A"), code);
    }

    private static String path(String type) {
        return "vault-crypto/src/main/java/docvault/test/" + type + ".java";
    }

    @Test
    void tinkInsideOfTheModuleIsNoFault() {
        String code =
                """
                import com.google.crypto.tink.AccessesPartialKey;
                import com.google.crypto.tink.Aead;
                /** Uses {@link com.google.crypto.tink.Aead}. */
                public final class A {
                    private final Aead aead;
                    A(Aead aead) { this.aead = aead; }
                    @AccessesPartialKey
                    public byte[] lock(byte[] a) { Aead local = aead; return local.b(a); }
                    static Aead inside(Aead a) { return a; }
                    record B(Aead a) {}
                    public String text = "Aead";
                }
                """;
        Repository repository =
                Repository.empty()
                        .with(path("A"), code)
                        .with("vault-crypto/src/test/java/A.java", fault("public Aead a;").text());

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.pathsEndingWith(".java")) {
            if (path.startsWith("vault-crypto/src/main/java/")) {
                findings.addAll(checkFile(path, repository.text(path)));
            }
        }
        return findings;
    }

    private static List<Finding> checkFile(String path, String text) {
        String code = Comments.removeWithTexts(text);
        List<Finding> findings = new ArrayList<>();
        Set<String> names = new TreeSet<>();
        Matcher imported = IMPORT.matcher(code);
        while (imported.find()) {
            if (imported.group(1).equals("*")) {
                String fault = "imports a whole package of Tink, so nobody sees its types";
                findings.add(Finding.at(path, code, imported.start(), fault));
            } else {
                names.add(imported.group(1));
            }
        }
        names.add(Pattern.quote(TINK) + "\\.\\w+");
        Pattern tink = Pattern.compile("\\b(?:" + String.join("|", names) + ")\\b");
        findings.addAll(typesAndMethods(path, JavaFile.read(text), tink));
        Matcher field = PUBLIC_FIELD.matcher(code);
        while (field.find()) {
            if (tink.matcher(withoutAnnotations(field.group())).find()) {
                findings.add(Finding.at(path, code, field.start(), "a field shows a Tink type"));
            }
        }
        return findings;
    }

    private static List<Finding> typesAndMethods(String path, JavaFile file, Pattern tink) {
        List<Part> parts = new ArrayList<>(file.types());
        parts.addAll(file.methods());
        List<Finding> findings = new ArrayList<>();
        for (Part part : parts) {
            String head = withoutAnnotations(file.head(part));
            if (isPublic(part.head(), head) && tink.matcher(head).find()) {
                String fault = part.head().name() + " shows a Tink type";
                findings.add(new Finding(path, file.firstLine(part), fault));
            }
        }
        return findings;
    }

    private static String withoutAnnotations(String code) {
        return ANNOTATION.matcher(code).replaceAll(" ");
    }

    /** All members of an interface are public but the private ones. */
    private static boolean isPublic(Head part, String head) {
        return PUBLIC.matcher(head).find()
                || (part.isIn("interface") && !head.matches("(?s).*\\bprivate\\b.*"));
    }
}
