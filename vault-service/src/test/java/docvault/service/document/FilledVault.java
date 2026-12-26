package docvault.service.document;

import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.Tx;
import java.util.List;

/** Raw rows that fill a vault up to a limit. Nobody can open them. */
final class FilledVault {

    private static final String PLANS =
            """
            INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, target_id, due_at)
            SELECT gen_random_uuid(), current_setting('docvault.sub'), v.id, 'UPLOAD',
                   gen_random_uuid(), now() + interval '1 hour'
              FROM vault.vault v, generate_series(1, ?)
            """;

    /** All documents are in one upload. */
    private static final String DOCUMENTS =
            """
            WITH one AS (INSERT INTO vault.upload (vault_id, id, locked_content)
                         SELECT id, gen_random_uuid(), '\\x01' FROM vault.vault
                         RETURNING vault_id, id)
            INSERT INTO vault.document (vault_id, id, upload_id, locked_content)
            SELECT one.vault_id, gen_random_uuid(), one.id, '\\x01'
              FROM one, generate_series(1, ?)
            """;

    private static final String FILE =
            """
            INSERT INTO vault.stored_object
              (vault_id, id, object_name, owner_id, owner_type, kind, padded_bytes, state, stored_at)
            SELECT id, gen_random_uuid(), gen_random_uuid(), gen_random_uuid(),
                   CASE WHEN ? = 'UPLOAD_FILE' THEN 'upload' ELSE 'page_set' END, ?, ?, ?,
                   CASE WHEN ? = 'STORED' THEN now() END
              FROM vault.vault
            """;

    /** Uploads, the data keys of uploads, plans and request keys. */
    private static final String COUNTS =
            """
            SELECT concat_ws(' ', (SELECT count(*) FROM vault.upload),
                             (SELECT count(*) FROM vault.data_key WHERE record_type = 'upload'),
                             (SELECT count(*) FROM vault.deletion_task WHERE state = 'PLANNED'),
                             (SELECT count(*) FROM vault.idempotency_key))
            """;

    private FilledVault() {}

    /** So many announced uploads whose content has not come. */
    static int addPlans(Tx tx, int number) {
        return tx.update(PLANS, statement -> statement.setInt(1, number));
    }

    static int addDocuments(Tx tx, int number) {
        return tx.update(DOCUMENTS, statement -> statement.setInt(1, number));
    }

    static int addFile(Tx tx, String kind, String state, long paddedBytes) {
        return tx.update(
                FILE,
                statement -> {
                    statement.setString(1, kind);
                    statement.setString(2, kind);
                    statement.setLong(3, paddedBytes);
                    statement.setString(4, state);
                    statement.setString(5, state);
                });
    }

    /** "uploads keys plans request-keys" of this user. */
    static String counts(TestUsers users, String sub) {
        return rows(users, sub, COUNTS).getFirst();
    }

    static List<String> rows(TestUsers users, String sub, String sql) {
        return users.asUser(sub, tx -> tx.list(sql, Binder.NONE, row -> row.getString(1)));
    }
}
