package docvault.service.db;

import docvault.service.db.TestDatabase.Role;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * What the migrated database really has, from the catalog of PostgreSQL. So a new table is in each
 * test without a change of the test. The schemas "test_..." belong to other tests.
 */
final class Catalog {

    /** The table has its schema in the name, for example vault.vault. */
    record Column(String table, String name, String type) {}

    record Table(
            String name, String owner, boolean enabled, boolean forced, List<String> policies) {}

    /** Views too: a view can show a column to a role that has no right on its table. */
    private static final String COLUMNS =
            """
            SELECT n.nspname || '.' || c.relname, a.attname, format_type(a.atttypid, a.atttypmod)
              FROM pg_class c
              JOIN pg_namespace n ON n.oid = c.relnamespace
              JOIN pg_attribute a ON a.attrelid = c.oid
             WHERE c.relkind IN ('r', 'p', 'v', 'm', 'f')
               AND a.attnum > 0 AND NOT a.attisdropped
               AND n.nspname !~ '^(pg_|information_schema$|test_)'
             ORDER BY 1, a.attnum
            """;

    /**
     * Each table whose rows need the row of a vault or of a user, also over other tables. Such a
     * table can have no column with a name that says so.
     */
    private static final String BELOW_A_USER =
            """
            WITH RECURSIVE below (oid) AS (
              VALUES ('vault.vault'::regclass::oid), ('vault.app_user'::regclass::oid)
              UNION
              SELECT f.conrelid FROM pg_constraint f JOIN below b ON b.oid = f.confrelid
               WHERE f.contype = 'f')
            SELECT n.nspname || '.' || c.relname
              FROM below b
              JOIN pg_class c ON c.oid = b.oid
              JOIN pg_namespace n ON n.oid = c.relnamespace
             ORDER BY 1
            """;

    private static final String TABLES =
            """
            SELECT n.nspname || '.' || c.relname, pg_get_userbyid(c.relowner),
                   c.relrowsecurity, c.relforcerowsecurity
              FROM pg_class c
              JOIN pg_namespace n ON n.oid = c.relnamespace
             WHERE c.relkind IN ('r', 'p', 'v', 'm', 'f')
               AND n.nspname !~ '^(pg_|information_schema$|test_)'
             ORDER BY 1
            """;

    /** PostgreSQL writes a rule with a subquery in more than one line. */
    private static final String POLICIES =
            """
            SELECT schemaname || '.' || tablename,
                   regexp_replace(
                     concat_ws(' ', policyname, permissive, cmd, roles,
                               'USING', coalesce(qual, '-'), 'CHECK', coalesce(with_check, '-')),
                     '\\s+', ' ', 'g')
              FROM pg_policies
             ORDER BY 1, 2
            """;

    private Catalog() {}

    static List<Column> columns() throws SQLException {
        return TestSql.rows(Role.APP, COLUMNS).stream()
                .map(row -> new Column(row.get(0), row.get(1), row.get(2)))
                .toList();
    }

    static List<String> tablesBelowAUser() throws SQLException {
        return TestSql.rows(Role.APP, BELOW_A_USER).stream().map(List::getFirst).toList();
    }

    static List<Table> tables() throws SQLException {
        Map<String, List<String>> policies =
                TestSql.rows(Role.APP, POLICIES).stream()
                        .collect(
                                Collectors.groupingBy(
                                        List::getFirst,
                                        Collectors.mapping(List::getLast, Collectors.toList())));
        return TestSql.rows(Role.APP, TABLES).stream()
                .map(row ->
                        new Table(
                                row.get(0),
                                row.get(1),
                                row.get(2).equals("t"),
                                row.get(3).equals("t"),
                                policies.getOrDefault(row.get(0), List.of())))
                .toList();
    }
}
