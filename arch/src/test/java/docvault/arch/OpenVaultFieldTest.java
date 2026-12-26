package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.JavaFile.Part;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-39: only the package "session" keeps an OpenVault, the holder of a vault key (part 01,
 * section 11.1). Other code gets it for one piece of work, as a parameter or a local variable. A
 * field or a record component could keep it after the lock.
 */
class OpenVaultFieldTest extends ArchitectureTest {

    private static final String SERVICE = "vault-service/src/main/java/docvault/service/";
    private static final String OWNER = SERVICE + "session/";

    private static final Pattern NAME = Pattern.compile("\\bOpenVault\\b");
    private static final Pattern BLOCK = Pattern.compile("\\{[^{}]*}");
    private static final Pattern ANNOTATION =
            Pattern.compile("@(?!interface\\b)[\\w.]+(?:\\s*\\([^()]*\\))?");
    private static final Pattern MEMBER = Pattern.compile("[^;]+");
    private static final Pattern TYPE = Pattern.compile("\\b(?:class|interface|enum|record)\\b");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-39",
                OpenVaultFieldTest::check,
                List.of(
                        fault("class A { private OpenVault a; }"),
                        fault("class A { static OpenVault a = null; }"),
                        fault("class A { docvault.service.session.OpenVault a; }"),
                        fault("class A { private final Map<VaultId, OpenVault> a = b(); }"),
                        fault("class A { @Inject(\"b\") volatile OpenVault[] a; }"),
                        fault("class A { Supplier<OpenVault> a = () -> { return b(); }; }"),
                        fault("class A { void a() {} OpenVault b; }"),
                        fault("class A { static class B { int a; OpenVault b; } }"),
                        fault("class A { void a() { new B() { OpenVault b; }.c(); } }"),
                        fault("record A(int a, OpenVault b) {}"),
                        fault("record A(List<OpenVault> a) { int b() { return 0; } }"),
                        new PlantedFault(
                                "TEST-module/src/main/java/docvault/test/A.java",
                                "class A { OpenVault a; }\n")),
                List.of());
    }

    private static PlantedFault fault(String code) {
        return new PlantedFault(SERVICE + "test/A.java", code + "\n");
    }

    @Test
    void aParameterAndTheOwnPackageAreNoFault() {
        String good =
                """
                import docvault.service.session.OpenVault;
                /** Uses an OpenVault a; */
                class A implements VaultWork<OpenVault> {
                    private final OpenVaults vaults;
                    private final String a = "OpenVault a;";
                    private final int b = c(OpenVault.class);
                    A(OpenVaults vaults) { this.vaults = vaults; }
                    void a(OpenVault vault) { OpenVault local = vault; }
                    OpenVault b(OpenVault vault) { return vault; }
                    interface B { void store(OpenVault vault, Tx tx); }
                }
                """;
        String own = "class OpenVaults { private OpenVault a; record B(OpenVault b) {} }\n";
        Repository repository =
                Repository.empty()
                        .with(SERVICE + "test/A.java", good)
                        .with(OWNER + "OpenVaults.java", own)
                        .with("vault-service/src/test/java/B.java", "class B { OpenVault a; }\n");

        assertEquals(List.of(), check(repository));
    }

    @Test
    void theFindingNamesTheLineOfTheField() {
        String code = "class A {\n    void a() {\n    }\n\n    OpenVault b;\n}\n";
        Repository repository = Repository.empty().with(SERVICE + "test/A.java", code);

        assertEquals(List.of(5), check(repository).stream().map(Finding::line).toList());
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.pathsEndingWith(".java")) {
            if (path.contains("/src/main/java/") && !path.startsWith(OWNER)) {
                String text = repository.text(path);
                if (NAME.matcher(text).find()) {
                    addFields(findings, path, text);
                }
            }
        }
        return findings;
    }

    private static void addFields(List<Finding> findings, String path, String text) {
        JavaFile file = JavaFile.read(text);
        String code = Comments.removeWithTexts(text);
        for (Part type : file.types()) {
            if (type.head().word().equals("record") && NAME.matcher(file.parameters(type)).find()) {
                findings.add(
                        new Finding(path, file.firstLine(type), "a record keeps an OpenVault"));
            }
            // The body starts with its bracket. The members of inner types are looked at alone.
            Matcher member = MEMBER.matcher(withoutBlocks(file.body(type).substring(1)));
            while (member.find()) {
                Matcher name = NAME.matcher(declaration(member.group()));
                if (name.find()) {
                    int place = type.head().end() + 1 + member.start() + name.start();
                    findings.add(Finding.at(path, code, place, "a field keeps an OpenVault"));
                }
            }
        }
    }

    /** What stands before the "=" of a field, or nothing for a method and a type. */
    private static String declaration(String member) {
        String head = blankAll(ANNOTATION, member, ' ').split("=", 2)[0];
        return head.contains("(") || TYPE.matcher(head).find() ? "" : head;
    }

    /** Each block ends a member, as a ";" does. */
    private static String withoutBlocks(String body) {
        String before = "";
        String result = body;
        while (!result.equals(before)) {
            before = result;
            result = blankAll(BLOCK, result, ';');
        }
        return result;
    }

    /** Each character keeps its place. The first one is the mark. */
    private static String blankAll(Pattern part, String text, char mark) {
        return part.matcher(text).replaceAll(found -> blank(found, mark));
    }

    private static String blank(MatchResult found, char mark) {
        return mark + found.group().substring(1).replaceAll("[^\\n]", " ");
    }
}
