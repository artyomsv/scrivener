package docvault.arch;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * T-ARC-44: a record of the service that names a person of the vault is in the list of this rule,
 * with the way its feature says that the person is used (part 03, section 9). Else a person could
 * go away and the record would name nobody. The rule looks at all records, because a part of a
 * locked content can have its own file.
 */
class PersonUsesTest extends ArchitectureTest {

    private static final String SERVICE = "vault-service/src/main/java/docvault/service/";
    private static final Pattern RECORD = Pattern.compile("\\brecord\\s+\\w+[^(]*\\(");

    /**
     * An ID with "person" in its name, for example `Optional<Attribute<UUID>> person`, or any
     * `personId`.
     */
    private static final Pattern PERSON =
            Pattern.compile(
                    "\\b(?:UUID|\\w*Id)[>\\s]+\\w*[pP]erson(?:s|Ids?)?\\b|\\bpersonIds?\\b");

    private static final String TEXT = "a record names a person. Write a bean of PersonUses";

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
                                "record TestContentV12(List<UUID> personIds) {}\n"),
                        new PlantedFault(
                                SERVICE + "test/TestContentV2.java",
                                "record TestContentV2(int a, Optional<Attribute<UUID>> person)"
                                        + " {}\n"),
                        new PlantedFault(
                                SERVICE + "test/TestPart.java",
                                "record TestPart<T>(T a, @Nullable UUID\n otherPerson) {}\n"),
                        new PlantedFault(
                                SERVICE + "test/TestOuter.java",
                                "class TestOuter { record Inner(PersonId person) {} }\n")),
                permitted());
    }

    private static List<Allowed> permitted() {
        return List.of(
                new Allowed(
                        SERVICE + "vault/VaultContentV1.java",
                        TEXT,
                        "It is the list of the persons itself"),
                new Allowed(
                        SERVICE + "vault/PersonView.java",
                        TEXT,
                        "It is a person in a request and in an answer. Nothing stores it"),
                new Allowed(
                        SERVICE + "document/DocumentContentV1.java",
                        TEXT,
                        "No code of the service writes it yet. The first one that does"
                                + " brings the bean and names it here"),
                new Allowed(
                        SERVICE + "document/DocumentView.java",
                        TEXT,
                        "It is a document in an answer. Nothing stores it"),
                new Allowed(
                        SERVICE + "document/ValueSetContentV1.java",
                        TEXT,
                        "No code of the service writes it yet. The first one that does"
                                + " brings the bean and names it here"),
                new Allowed(
                        SERVICE + "search/CatalogueEntry.java",
                        TEXT,
                        "It is a copy of the document in the search index, and the"
                                + " document says that the person is used"),
                new Allowed(
                        SERVICE + "period/FrozenFilingContentV1.java",
                        TEXT,
                        "The frozen copy has the name of the person too, so it needs no"
                                + " person of today"));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.pathsEndingWith(".java")) {
            if (path.startsWith(SERVICE)) {
                String code = Comments.removeWithTexts(repository.text(path));
                Matcher record = RECORD.matcher(code);
                Matcher person = PERSON.matcher(code);
                while (record.find()) {
                    person.region(record.end(), endOf(code, record.end()));
                    if (person.find()) {
                        findings.add(Finding.at(path, code, person.start(), TEXT));
                    }
                }
            }
        }
        return findings;
    }

    /** The place of the bracket that ends the components. An annotation there can have its own. */
    private static int endOf(String code, int start) {
        int open = 1;
        int end = start;
        while (open > 0 && end < code.length()) {
            char sign = code.charAt(end);
            open += sign == '(' ? 1 : sign == ')' ? -1 : 0;
            end++;
        }
        return end;
    }
}
