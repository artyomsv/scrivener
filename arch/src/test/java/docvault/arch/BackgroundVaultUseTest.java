package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-41: only named classes use an open vault without the session of a request (part 01, section
 * 11.1). That form of withVault is for background work: any session of the vault permits it. In a
 * path it would open the vault for a browser that has not unlocked it.
 */
@Covers("NFR-10")
class BackgroundVaultUseTest extends ArchitectureTest {

    private static final String SERVICE = "vault-service/src/main/java/docvault/service/";

    /** It declares both forms. */
    private static final String OWNER = SERVICE + "session/OpenVaults.java";

    /** A new entry needs a security review first. Its reason names the background work. */
    private static final List<Allowed> BACKGROUND_WORK = List.of();

    /** The vault, the session and the work. */
    private static final int WITH_A_SESSION = 3;

    /** A method reference does not show which form it means. */
    private static final Pattern USE =
            Pattern.compile("::\\s*withVault\\b|\\bwithVault\\s*(?<call>\\()");

    /** Its comma is not between two arguments. The arrow of a lambda is no end of it. */
    private static final Pattern TYPE_ARGUMENTS = Pattern.compile("<[\\w\\s.,?&\\[\\]]*>");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-41",
                BackgroundVaultUseTest::check,
                List.of(
                        fault("vaults.withVault(id, work);"),
                        fault("vaults.withVault(id, (tx, ref, open) -> b(tx, ref));"),
                        fault(
                                "vaults\n"
                                    + ".<String> withVault (\n"
                                    + "id,\n"
                                    + "(tx, ref, open) -> { b(c, d); });"),
                        fault("vaults.withVault(id(b, c), work);"),
                        fault("vaults.withVault(id, new Work<Map<A, B>, C>());"),
                        fault("vaults.withVault(id, /* session, */ work);"),
                        fault("vaults.withVault(id, b(\"c, d\"));"),
                        fault("BiFunction<VaultId, VaultWork<A>, A> b = vaults::withVault;"),
                        new PlantedFault(
                                SERVICE + "session/A.java",
                                "class A { void a() { vaults.withVault(id, work); } }\n"),
                        new PlantedFault(
                                "TEST-module/src/main/java/docvault/test/A.java",
                                "class A { void a() { vaults.withVault(id, work); } }\n")),
                BACKGROUND_WORK);
    }

    private static PlantedFault fault(String statement) {
        return new PlantedFault(
                SERVICE + "test/A.java", "class A { void a() { " + statement + " } }\n");
    }

    @Test
    void aUseWithTheSessionOfTheRequestIsNoFault() {
        String good =
                """
                /** Not {@link OpenVaults#withVault} and not withVault(id, work). */
                class A {
                    void a() {
                        vaults.withVault(id, session, work);
                        vaults.withVault(
                                id(b, c),
                                request.session().get(),
                                (tx, ref, open) -> {
                                    d(tx, new HashMap<E, F>());
                                    return new int[] {1, 2};
                                });
                    }
                }
                """;
        String declared =
                "class OpenVaults { <T> T withVault(VaultId id, VaultWork<T> work) {} }\n";
        Repository repository =
                Repository.empty()
                        .with(SERVICE + "test/A.java", good)
                        .with(OWNER, declared)
                        .with("vault-service/src/test/java/B.java", "a.withVault(id, work);\n");

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.pathsEndingWith(".java")) {
            if (path.contains("/src/main/java/") && !path.equals(OWNER)) {
                String code = withoutTypeArguments(Comments.removeWithTexts(repository.text(path)));
                Matcher use = USE.matcher(code);
                while (use.find()) {
                    boolean isCall = use.group("call") != null;
                    if (!isCall || arguments(code, use.end()) != WITH_A_SESSION) {
                        findings.add(
                                Finding.at(path, code, use.start(), "withVault without a session"));
                    }
                }
            }
        }
        return findings;
    }

    /** The inner ones first. Each keeps its length and its lines. */
    private static String withoutTypeArguments(String code) {
        String before = "";
        String result = code;
        while (!result.equals(before)) {
            before = result;
            result =
                    TYPE_ARGUMENTS
                            .matcher(result)
                            .replaceAll(found -> found.group().replaceAll("[^\\n]", " "));
        }
        return result;
    }

    /** Counts up to the bracket that ends the call. */
    private static int arguments(String code, int start) {
        int depth = 1;
        int count = 1;
        for (int at = start; at < code.length() && depth > 0; at++) {
            char sign = code.charAt(at);
            if ("([{".indexOf(sign) >= 0) {
                depth++;
            } else if (")]}".indexOf(sign) >= 0) {
                depth--;
            } else if (sign == ',' && depth == 1) {
                count++;
            }
        }
        return count;
    }
}
