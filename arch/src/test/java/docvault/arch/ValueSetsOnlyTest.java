package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-47: only ValueSets uses the DAO and the format of the values. It locks the row of the vault
 * first, and it compares the document of the content with the one of the row (part 02, section
 * 6.11). Another caller could forget one of the two. So no other DAO names the table in its SQL
 * too. Only RowDeletionDao does: it reads the IDs for the data keys that go.
 */
@Covers("NFR-05")
class ValueSetsOnlyTest extends ArchitectureTest {

    private static final String DOCUMENT = "vault-service/src/main/java/docvault/service/document/";

    private static final Pattern NAME = Pattern.compile("\\bValueSet(?:Dao|Format)\\b");

    /** The table in a text of SQL. A list after FROM has no word before the table. */
    private static final Pattern TABLE =
            Pattern.compile(
                    "(?i)\\bvault\\s*\\.\\s*value_set\\b"
                            + "|\\b(?:from|join|into|update|table)\\s+(?:only\\s+)?value_set\\b");

    private static final String IN_SQL = "value_set in SQL";

    private static final String THE_ONLY_WAY = "It has the lock and the comparison";
    private static final String ITSELF = "It is the class itself";

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-47",
                ValueSetsOnlyTest::check,
                List.of(
                        fault("import docvault.service.document.dao.ValueSetDao;\nclass A {}"),
                        fault("class A { void a(ValueSetDao values) { values.add(b); } }"),
                        fault("class A { Object a = new ValueSetFormat(); }"),
                        fault(
                                "class A { Object a = docvault.service.document.dao.ValueSetDao.B; }"),
                        fault("class A { Supplier<?> a = ValueSetFormat::new; }"),
                        inDao("SELECT id FROM vault.value_set WHERE id = ?"),
                        inDao("SELECT a FROM vault.document d JOIN vault.value_set v ON true"),
                        inDao("SELECT a FROM vault.document d, vault.value_set v"),
                        inDao("INSERT INTO vault.value_set (id) VALUES (?)"),
                        inDao("UPDATE vault.value_set SET version = ?"),
                        inDao("delete from only value_set"),
                        // A class beside ValueSets needs it too
                        new PlantedFault(
                                DOCUMENT + "RowDeletion.java",
                                "class A { private ValueSetDao values; }\n"),
                        // Each class knows only itself
                        new PlantedFault(
                                DOCUMENT + "dao/ValueSetDao.java",
                                "class ValueSetDao { Object a = new ValueSetFormat(); }\n")),
                List.of(
                        new Allowed(DOCUMENT + "ValueSets.java", "ValueSetDao", THE_ONLY_WAY),
                        new Allowed(DOCUMENT + "ValueSets.java", "ValueSetFormat", THE_ONLY_WAY),
                        new Allowed(DOCUMENT + "dao/ValueSetDao.java", "ValueSetDao", ITSELF),
                        new Allowed(DOCUMENT + "dao/ValueSetDao.java", IN_SQL, ITSELF),
                        new Allowed(
                                DOCUMENT + "dao/RowDeletionDao.java",
                                IN_SQL,
                                "It reads only the IDs of rows that go"),
                        new Allowed(DOCUMENT + "ValueSetFormat.java", "ValueSetFormat", ITSELF)));
    }

    private static PlantedFault fault(String code) {
        return new PlantedFault(
                "vault-service/src/main/java/docvault/service/test/A.java", code + "\n");
    }

    private static PlantedFault inDao(String sql) {
        return new PlantedFault(
                DOCUMENT + "dao/DocumentDao.java",
                "class A { private static final String B = \"" + sql + "\"; }\n");
    }

    @Test
    void commentsTestsAndTheServiceAreNoFault() {
        String code =
                """
                /** Not {@link ValueSetDao}. */
                class A {
                    String a = "ValueSetFormat";
                    private ValueSets values;
                    // FROM vault.value_set
                    String b = "value_set";
                    String c = "SELECT a FROM vault.value_set_other";
                    private LockedValueSet row;
                }
                """;
        Repository repository =
                Repository.empty()
                        .with(DOCUMENT + "A.java", code)
                        .with(
                                "vault-service/src/test/java/docvault/TestA.java",
                                "class A { Object a = new ValueSetDao(); }\n");

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        return repository.pathsEndingWith(".java").stream()
                .filter(path -> path.contains("/src/main/java/"))
                .flatMap(path -> uses(path, repository.text(path)))
                .toList();
    }

    private static Stream<Finding> uses(String path, String text) {
        String code = Comments.removeWithTexts(text);
        String withTexts = Comments.remove(path, text);
        return Stream.concat(
                NAME.matcher(code)
                        .results()
                        .map(found -> Finding.at(path, code, found.start(), found.group())),
                TABLE.matcher(withTexts)
                        .results()
                        .map(found -> Finding.at(path, withTexts, found.start(), IN_SQL)));
    }
}
