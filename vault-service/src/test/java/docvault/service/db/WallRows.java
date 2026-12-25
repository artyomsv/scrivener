package docvault.service.db;

import docvault.service.db.TestDatabase.Role;
import java.io.IOException;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** One row of each table with rows of a user, for the test of the wall in the database. */
final class WallRows {

    /** A user with a vault. The other IDs of all rows are the same, so a row finds its parent. */
    record User(String sub, UUID vault, UUID id) {

        static User named(String sub) {
            return new User(sub, UUID.randomUUID(), UUID.randomUUID());
        }

        String fill(String insert) {
            return insert.replace("{sub}", sub)
                    .replace("{vault}", vault.toString())
                    .replace("{id}", id.toString());
        }

        /** What the column of the owner holds in a row of this user. */
        String key(String column) {
            return switch (column) {
                case "vault_id" -> vault.toString();
                case "log_user_id" -> id.toString();
                default -> sub;
            };
        }
    }

    /**
     * A table without a row here makes the test red. A new table stands below the tables to which
     * its row points.
     */
    static final Map<String, String> INSERTS = inserts();

    private static final Pattern USER_SCHEMA = Pattern.compile("(?:vault|session|audit)\\..+");

    private WallRows() {}

    private static Map<String, String> inserts() {
        Map<String, String> inserts = new LinkedHashMap<>();
        inserts.put(
                "vault.app_user",
                "INSERT INTO vault.app_user (sub, log_user_id) VALUES ('{sub}', '{id}')");
        inserts.put(
                "vault.vault",
                "INSERT INTO vault.vault (id, owner_sub) VALUES ('{vault}', '{sub}')");
        inserts.put(
                "vault.idempotency_key",
                """
                INSERT INTO vault.idempotency_key
                  (sub, key_hash, route, body_check, record_id, expires_at)
                VALUES ('{sub}', sha256('TEST-key'), 'POST /api/test', sha256('TEST-body'), '{id}',
                        now() + interval '1 day')
                """);
        inserts.put(
                "audit.access_log",
                "INSERT INTO audit.access_log (log_user_id, action) VALUES ('{id}', 'LOGIN')");
        return inserts;
    }

    static void add(User user) throws SQLException {
        for (String insert : INSERTS.values()) {
            TestSql.run(Role.APP, TestSql.actAs(user.sub()) + user.fill(insert));
        }
    }

    /** As the superuser, because the app may not delete from each table. */
    static void remove(User user) throws IOException, InterruptedException, SQLException {
        Map<String, List<String>> columns = columns();
        for (String table : List.copyOf(INSERTS.keySet()).reversed()) {
            String key = keyColumn(columns.get(table));
            TestDatabase.shared()
                    .asSuperuser(
                            "DELETE FROM %s WHERE %s = '%s'".formatted(table, key, user.key(key)));
        }
    }

    /** The columns of all tables with rows of a user, from the catalog. */
    static Map<String, List<String>> columns() throws SQLException {
        return Catalog.columns().stream()
                .filter(column -> USER_SCHEMA.matcher(column.table()).matches())
                .collect(
                        Collectors.groupingBy(
                                Catalog.Column::table,
                                TreeMap::new,
                                Collectors.mapping(Catalog.Column::name, Collectors.toList())));
    }

    /** The column that names the owner of a row. Empty when no column does. */
    static String keyColumn(List<String> columns) {
        for (String key : List.of("sub", "owner_sub", "vault_id", "log_user_id")) {
            if (columns.contains(key)) {
                return key;
            }
        }
        return "";
    }
}
