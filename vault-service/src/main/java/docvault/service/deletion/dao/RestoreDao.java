package docvault.service.deletion.dao;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.vault.VaultId;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The mark of a restored database and the tasks that come from the delete list, for the worker role
 * (docs/spec/02, section 14.3).
 */
@Singleton
public class RestoreDao {

    /** At ROWS no key, no file and no row of the vault is left. Keycloak can be away for days. */
    private static final String READ =
            """
            SELECT restored_at IS NOT NULL, confirmed_list,
                   (SELECT count(*) FROM vault.deletion_task
                     WHERE after_restore AND state IN ('PLANNED', 'RUNNING')
                       AND NOT (target_type = 'ACCOUNT' AND step IN ('ROWS', 'LOGIN')))
              FROM ops.installation
            """;

    private static final String CONFIRM =
            "UPDATE ops.installation SET confirmed_list = ? WHERE restored_at IS NOT NULL";

    private static final String END =
            """
            UPDATE ops.installation SET restored_at = NULL, confirmed_list = NULL
             WHERE restored_at IS NOT NULL AND confirmed_list = ?
            """;

    private static final String OWNER = "SELECT owner_sub FROM vault.vault WHERE id = ?";

    /** Nobody may cancel the deletion, and a user has only one open task. */
    private static final String DELETE_PLANNED_ACCOUNT =
            """
            DELETE FROM vault.deletion_task
             WHERE sub = ? AND target_type = 'ACCOUNT' AND state = 'PLANNED'
            """;

    private static final String WAIT_FOR_ACCOUNT =
            """
            UPDATE vault.deletion_task SET after_restore = true
             WHERE sub = ? AND target_type = 'ACCOUNT' AND state = 'RUNNING'
            """;

    private static final String WAIT_FOR_RECORD =
            """
            UPDATE vault.deletion_task SET after_restore = true
             WHERE vault_id = ? AND target_type = ? AND target_id = ? AND state = 'RUNNING'
            """;

    /** The steps of an account start in RUNNING, those of a record in PLANNED. */
    private static final String ADD =
            """
            INSERT INTO vault.deletion_task
              (id, sub, vault_id, target_type, target_id, state, after_restore)
            VALUES (?, ?, ?, ?, ?, ?, true)
            """;

    /** The migration made the one row, so a missing one is a fault. */
    public RestoreState read(Tx tx) {
        return tx.one(
                        READ,
                        Binder.NONE,
                        row ->
                                new RestoreState(
                                        row.getBoolean(1),
                                        Optional.ofNullable(row.getString(2)),
                                        row.getInt(3)))
                .orElseThrow();
    }

    /** False when this is no restored database. Then nothing changes. */
    public boolean confirm(Tx tx, String hash) {
        return tx.update(CONFIRM, statement -> statement.setString(1, hash)) == 1;
    }

    /** False when the mark is gone, or when this list is not the confirmed one. */
    public boolean end(Tx tx, String hash) {
        return tx.update(END, statement -> statement.setString(1, hash)) == 1;
    }

    public List<List<String>> vaults(Tx tx) {
        return tx.list(
                "SELECT id, owner_sub FROM vault.vault",
                Binder.NONE,
                row -> List.of(row.getString(1), row.getString(2)));
    }

    /** The user of this vault. */
    public Optional<String> ownerOf(Tx tx, VaultId vault) {
        return tx.one(
                OWNER, statement -> statement.setObject(1, vault.value()), row -> row.getString(1));
    }

    /** The open deletion of this account goes on. False when there is none. */
    public boolean waitForAccount(Tx tx, String sub) {
        tx.update(DELETE_PLANNED_ACCOUNT, statement -> statement.setString(1, sub));
        return tx.update(WAIT_FOR_ACCOUNT, statement -> statement.setString(1, sub)) == 1;
    }

    /** The same for a record. */
    public boolean waitForRecord(Tx tx, TaskRow record) {
        int changed =
                tx.update(
                        WAIT_FOR_RECORD,
                        statement -> {
                            statement.setObject(1, vaultOf(record));
                            statement.setString(2, record.target().name());
                            statement.setObject(3, record.targetId());
                        });
        return changed > 0;
    }

    /** A deletion of an account that nobody can cancel. The service waits for it. */
    public void addAccount(Tx tx, TaskRow task) {
        add(tx, task, "RUNNING");
    }

    /** The deletion of a record, and it is due now. The service waits for it. */
    public void addRecord(Tx tx, TaskRow task) {
        add(tx, task, "PLANNED");
    }

    private static void add(Tx tx, TaskRow task, String state) {
        tx.update(
                ADD,
                statement -> {
                    statement.setObject(1, task.id());
                    statement.setString(2, task.sub());
                    statement.setObject(3, vaultOf(task));
                    statement.setString(4, task.target().name());
                    statement.setObject(5, task.targetId());
                    statement.setString(6, state);
                });
    }

    private static UUID vaultOf(TaskRow task) {
        return task.vault().map(VaultId::value).orElse(null);
    }
}
