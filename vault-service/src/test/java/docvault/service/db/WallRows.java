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
                "vault.unlock_method",
                "INSERT INTO vault.unlock_method (id, vault_id, kind)"
                        + " VALUES ('{id}', '{vault}', 'VAULT_CODE')");
        inserts.put(
                "vault.data_key",
                "INSERT INTO vault.data_key (id, vault_id, record_type, record_id, part, version,"
                        + " epoch, locked_key) VALUES ('{id}', '{vault}', 'vault', '{vault}',"
                        + " 'content', 1, 1, '\\x01')");
        inserts.put(
                "vault.old_vault_key",
                "INSERT INTO vault.old_vault_key (vault_id, old_epoch, new_epoch, locked_key)"
                        + " VALUES ('{vault}', 1, 2, '\\x01')");
        inserts.put(
                "vault.key_change",
                "INSERT INTO vault.key_change (vault_id, new_epoch, kind, total_rows)"
                        + " VALUES ('{vault}', 2, 'RELOCK', 0)");
        inserts.put(
                "vault.idempotency_key",
                """
                INSERT INTO vault.idempotency_key
                  (sub, key_hash, route, body_check, record_id, expires_at)
                VALUES ('{sub}', sha256('TEST-key'), 'POST /api/test', sha256('TEST-body'), '{id}',
                        now() + interval '1 day')
                """);
        inserts.put("vault.test_note", "INSERT INTO vault.test_note (sub) VALUES ('{sub}')");
        addRecordRows(inserts);
        addSessionRows(inserts);
        inserts.put(
                "audit.access_log",
                "INSERT INTO audit.access_log (log_user_id, action) VALUES ('{id}', 'LOGIN')");
        return inserts;
    }

    private static void addDocumentRows(Map<String, String> inserts) {
        inserts.put(
                "vault.stored_object",
                """
                INSERT INTO vault.stored_object
                  (id, vault_id, object_name, owner_type, owner_id, kind, padded_bytes)
                VALUES ('{id}', '{vault}', gen_random_uuid(), 'upload', '{id}', 'UPLOAD_FILE', 256)
                """);
        inserts.put(
                "vault.upload",
                "INSERT INTO vault.upload (id, vault_id, locked_content)"
                        + " VALUES ('{id}', '{vault}', '\\x01')");
        inserts.put(
                "vault.document",
                "INSERT INTO vault.document (id, vault_id, upload_id, locked_content)"
                        + " VALUES ('{id}', '{vault}', '{id}', '\\x01')");
        inserts.put(
                "vault.value_set",
                "INSERT INTO vault.value_set (id, vault_id, document_id, version, locked_content)"
                        + " VALUES ('{id}', '{vault}', '{id}', 1, '\\x01')");
    }

    private static void addRecordRows(Map<String, String> inserts) {
        addDocumentRows(inserts);
        inserts.put(
                "vault.index_snapshot",
                "INSERT INTO vault.index_snapshot (vault_id, padded_bytes, locked_content)"
                        + " VALUES ('{vault}', 0, '\\x01')");
        inserts.put(
                "vault.deletion_task",
                "INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, target_id)"
                        + " VALUES ('{id}', '{sub}', '{vault}', 'UPLOAD', '{id}')");
        inserts.put(
                "vault.period",
                "INSERT INTO vault.period (id, vault_id, locked_content)"
                        + " VALUES ('{id}', '{vault}', '\\x01')");
        inserts.put(
                "vault.filing",
                "INSERT INTO vault.filing (id, vault_id, period_id, locked_content)"
                        + " VALUES ('{id}', '{vault}', '{id}', '\\x01')");
        inserts.put(
                "vault.frozen_filing",
                "INSERT INTO vault.frozen_filing (id, vault_id, filing_id, locked_content)"
                        + " VALUES ('{id}', '{vault}', '{id}', '\\x01')");
    }

    private static void addSessionRows(Map<String, String> inserts) {
        inserts.put(
                "session.vault_session",
                """
                INSERT INTO session.vault_session
                  (lookup_id, id, sub, sid, vault_id, epoch, device_type, locked_vault_key,
                   idle_ends_at, total_ends_at)
                VALUES (sha256('{id}'), '{id}', '{sub}', 'TEST-login', '{vault}', 1, 'OTHER',
                        '\\x01', now(), now())
                """);
        inserts.put(
                "session.unlock_check",
                """
                INSERT INTO session.unlock_check (id, sub, sid, vault_id, purpose, expires_at)
                VALUES ('{id}', '{sub}', 'TEST-login', '{vault}', 'UNLOCK', now())
                """);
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
