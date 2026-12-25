package docvault.service.db;

import docvault.service.db.Catalog.Column;
import docvault.service.db.TestDatabase.Role;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * What docvault_worker can do. A right is a text like "SELECT vault.vault.id" or "DELETE
 * vault.job".
 */
final class WorkerRights {

    /** The columns of the rights in part 02, section 7.2. */
    private static final List<String> KINDS = List.of("SELECT", "INSERT", "UPDATE");

    private static final Pattern NAME = Pattern.compile("`(\\w+)`");

    private static final String IN_CATALOG =
            """
            SELECT k.kind || ' ' || n.nspname || '.' || c.relname || '.' || a.attname
              FROM pg_class c
              JOIN pg_namespace n ON n.oid = c.relnamespace
              JOIN pg_attribute a ON a.attrelid = c.oid
             CROSS JOIN (VALUES ('SELECT'), ('INSERT'), ('UPDATE'), ('REFERENCES')) AS k (kind)
             WHERE c.relkind IN ('r', 'p', 'v', 'm', 'f')
               AND a.attnum > 0 AND NOT a.attisdropped
               AND n.nspname !~ '^(pg_|information_schema$|test_)'
               AND has_column_privilege('docvault_worker', c.oid, a.attnum, k.kind)
             UNION ALL
            SELECT k.kind || ' ' || n.nspname || '.' || c.relname
              FROM pg_class c
              JOIN pg_namespace n ON n.oid = c.relnamespace
             CROSS JOIN (VALUES ('DELETE'), ('TRUNCATE'), ('TRIGGER')) AS k (kind)
             WHERE c.relkind IN ('r', 'p', 'v', 'm', 'f')
               AND n.nspname !~ '^(pg_|information_schema$|test_)'
               AND has_table_privilege('docvault_worker', c.oid, k.kind)
            """;

    private WorkerRights() {}

    /** The rights that the catalog knows. */
    static Set<String> inCatalog() throws SQLException {
        return TestSql.rows(Role.APP, IN_CATALOG).stream()
                .map(List::getFirst)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /** The columns that the role can really read. It asks for each one with raw SQL. */
    static Set<String> byAsking(List<Column> columns) throws SQLException {
        Set<String> readable = new TreeSet<>();
        try (Connection connection = TestDatabase.shared().connect(Role.WORKER);
                Statement statement = connection.createStatement()) {
            for (Column column : columns) {
                if (canRead(statement, column)) {
                    readable.add("SELECT " + column.table() + "." + column.name());
                }
            }
        }
        return readable;
    }

    private static boolean canRead(Statement statement, Column column) throws SQLException {
        try {
            statement.execute(
                    "SELECT \"%s\" FROM %s LIMIT 0".formatted(column.name(), column.table()));
            return true;
        } catch (SQLException e) {
            if (!TestSql.REFUSED.equals(e.getSQLState())) {
                throw e;
            }
            return false;
        }
    }

    /**
     * The rights of the specification for the tables that exist.
     *
     * @param lists the cells SELECT, INSERT, UPDATE and DELETE of each table
     */
    static Set<String> permitted(List<Column> columns, Map<String, List<String>> lists) {
        Map<String, List<String>> tables =
                columns.stream()
                        .collect(
                                Collectors.groupingBy(
                                        Column::table,
                                        Collectors.mapping(Column::name, Collectors.toList())));
        Set<String> rights = new TreeSet<>();
        tables.forEach((table, names) -> {
            List<String> cells = lists.getOrDefault(table, List.of("-", "-", "-", "-"));
            for (int index = 0; index < KINDS.size(); index++) {
                for (String name : names(cells.get(index), names)) {
                    rights.add(KINDS.get(index) + " " + table + "." + name);
                }
            }
            if (cells.get(KINDS.size()).equals("yes")) {
                rights.add("DELETE " + table);
            }
        });
        return rights;
    }

    /** The cell is "all", "all except ...", a list of names or "-". Never a locked column. */
    private static Set<String> names(String cell, List<String> all) {
        Set<String> named =
                NAME.matcher(cell)
                        .results()
                        .map(found -> found.group(1))
                        .collect(Collectors.toCollection(TreeSet::new));
        if (cell.startsWith("all")) {
            Set<String> others = new TreeSet<>(all);
            others.removeAll(named);
            named = others;
        }
        named.removeIf(name -> name.startsWith("locked_") || name.startsWith("sealed_"));
        return named;
    }

    static List<String> differences(Set<String> permitted, Set<String> real) {
        List<String> differences = new ArrayList<>();
        for (String right : real) {
            if (!permitted.contains(right)) {
                differences.add("against part 02, section 7.2: " + right);
            }
        }
        for (String right : permitted) {
            if (!real.contains(right)) {
                differences.add("missing: " + right);
            }
        }
        return differences;
    }
}
