package docvault.arch;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * T-ARC-44: a locked record that names a person of the vault is in the list of this rule, with the
 * way its feature says that the person is used (part 03, section 9). Else a person could go away
 * and the record would name nobody.
 */
class PersonUsesTest extends ArchitectureTest {

    private static final String SERVICE = "vault-service/src/main/java/docvault/service/";
    private static final Pattern CONTENT = Pattern.compile(".*ContentV\\d+\\.java");
    private static final Pattern PERSON = Pattern.compile("\\bpersonIds?\\b");
    private static final String TEXT = "a locked record names a person. Write a bean of PersonUses";

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-44",
                PersonUsesTest::check,
                List.of(
                        new PlantedFault(
                                SERVICE + "test/TestContentV1.java",
                                "record TestContentV1(Optional<UUID> personId) {}\n"),
                        new PlantedFault(
                                SERVICE + "test/TestContentV12.java",
                                "record TestContentV12(List<UUID> personIds) {}\n")),
                List.of(
                        new Allowed(
                                SERVICE + "vault/VaultContentV1.java",
                                TEXT,
                                "It is the list of the persons itself"),
                        new Allowed(
                                SERVICE + "period/FrozenFilingContentV1.java",
                                TEXT,
                                "The frozen copy has the name of the person too, so it needs no"
                                        + " person of today")));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.pathsEndingWith(".java")) {
            if (path.startsWith(SERVICE) && CONTENT.matcher(path).matches()) {
                String code = Comments.removeWithTexts(repository.text(path));
                Matcher person = PERSON.matcher(code);
                if (person.find()) {
                    findings.add(Finding.at(path, code, person.start(), TEXT));
                }
            }
        }
        return findings;
    }
}
