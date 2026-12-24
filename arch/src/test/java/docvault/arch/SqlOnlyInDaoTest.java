package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * T-ARC-05: only a "dao" package and docvault.service.db have SQL and the classes of JDBC. SQL is a
 * constant with "?" for each value, so no value of a user can become a part of a statement.
 */
@Covers("NFR-10")
class SqlOnlyInDaoTest extends ArchitectureTest {

    private static final Pattern JDBC = Pattern.compile("\\bjavax?\\.sql\\b");

    private static final Pattern PERMITTED =
            Pattern.compile(".*/dao/[^/]+\\.java|.*/docvault/service/db/[^/]+\\.java");

    private static final String SQL = "\"SELECT id FROM vault.test\"";
    private static final String CONSTANT = "private static final String SQL = " + SQL;

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-05",
                SqlOnlyInDaoTest::check,
                List.of(
                        outside("import java.sql.Connection;"),
                        outside("import javax.sql.*;"),
                        outside("class A { java.sql.ResultSet a; }"),
                        outside("class A { " + CONSTANT + "; }"),
                        outside("class A { String a = \"delete from vault.test\"; }"),
                        outside(
                                "class A { String a = \"\"\"\n"
                                        + "  UPDATE vault.test SET a = 0\n"
                                        + "\"\"\"; }"),
                        outside("class A { String a = b + \" JOIN vault.test\"; }"),
                        inDao("class A { void a() { tx.one(" + SQL + " + b); } }"),
                        inDao("class A { void a() { String b = " + SQL + "; b += c; } }"),
                        inDao("class A { static final String SQL = " + SQL + "; }"),
                        inDao("class A { " + CONSTANT + " + b(); }"),
                        inDao("class A { " + CONSTANT + ".formatted(B); }"),
                        inDao("class A { " + CONSTANT + " + B.C; }"),
                        inDao("class A { " + CONSTANT + " + B; }"),
                        inDao(
                                "class A { private static final String B = b(); "
                                        + CONSTANT
                                        + " + B; }"),
                        use("tx.one(SQL + a);"),
                        use("tx.one(a + SQL);"),
                        use("tx.one(SQL.formatted(a));"),
                        use("tx.one(String.format(SQL, a));"),
                        use("a.append(SQL);"),
                        use("String b = SQL;"),
                        use("return SQL;")),
                List.of());
    }

    private static PlantedFault outside(String code) {
        return new PlantedFault("TEST-module/src/main/java/docvault/test/A.java", code + "\n");
    }

    private static PlantedFault inDao(String code) {
        return new PlantedFault(
                "vault-service/src/main/java/docvault/service/test/dao/A.java", code + "\n");
    }

    /** A good constant that is used in a wrong way. */
    private static PlantedFault use(String statement) {
        return inDao("class A { " + CONSTANT + "; void a() { " + statement + " } }");
    }

    @Test
    void constantsInTheRightPlaceAreNoFault() {
        String dao =
                """
                package docvault.service.test.dao;
                import java.sql.ResultSet;
                class TestDao {
                    private static final String COLUMNS = "id, " + "version";
                    private static final String ONE =
                            "SELECT " + COLUMNS + " FROM vault.test WHERE id = ?";
                    private static final String ALL =
                            \"""
                            SELECT id FROM vault.test -- a "comment"
                            \""";
                    int a(Tx tx, int b) {
                        tx.list(b > 0 ? ONE : ALL, c -> c.setInt(1, b + 1), TestDao::map);
                        return tx.update(ONE, c -> c.setString(1, "a" + b));
                    }
                    public String toString() { return "TestDao[" + b + "]"; }
                }
                """;
        String other =
                """
                /** SELECT id FROM vault.test */
                class A {
                    String a = "Select a file" + b;
                    String c = "Update the app";
                }
                """;
        Repository repository =
                Repository.empty()
                        .with(inDao("").path(), dao)
                        .with("vault-service/src/main/java/docvault/service/db/B.java", dao)
                        .with("vault-service/src/test/java/docvault/service/C.java", dao)
                        .with(outside("").path(), other);

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.pathsEndingWith(".java")) {
            if (!path.contains("/src/main/java/")) {
                continue;
            }
            if (PERMITTED.matcher(path).matches()) {
                findings.addAll(SqlTexts.joined(path, repository.text(path)));
            } else {
                findings.addAll(repository.find(JDBC, List.of(path)));
                findings.addAll(SqlTexts.all(path, repository.text(path)));
            }
        }
        return findings;
    }
}
