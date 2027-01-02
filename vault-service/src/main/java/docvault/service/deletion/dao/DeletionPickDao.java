package docvault.service.deletion.dao;

import docvault.service.db.Tx;
import docvault.service.deletion.DeletionStep;
import docvault.service.deletion.DeletionTarget;
import docvault.service.vault.VaultId;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The table vault.deletion_task for the worker role (docs/spec/02, section 7.2). It finds the tasks
 * of all users and changes none.
 */
@Singleton
public class DeletionPickDao {

    /**
     * Only targets whose steps exist. The other records come with their own steps. An unlock method
     * waits in NEW until a key change has deleted its row (docs/spec/01, section 6.2). The order of
     * the random IDs has no meaning. It only visits each task once.
     */
    private static final String DUE =
            """
            SELECT id, sub, vault_id, target_type, target_id, step FROM vault.deletion_task
             WHERE state IN ('PLANNED', 'RUNNING') AND due_at <= now()
               AND (target_type IN ('ACCOUNT', 'UPLOAD', 'DOCUMENT')
                    OR (target_type = 'UNLOCK_METHOD' AND step <> 'NEW'))
               AND id > ?
             ORDER BY id LIMIT ?
            """;

    /** The next tasks whose time has come, after the given ID. */
    public List<TaskRow> due(Tx tx, UUID after, int most) {
        String due = DUE;
        if (Planted.is(Planted.Fault.NO_START_AFTER_A_STOP)) {
            due = DUE.replace("WHERE ", "WHERE step <> 'LOCKED_OUT' AND ");
        }
        if (Planted.is(Planted.Fault.THE_CANCEL_COMES_BACK)) {
            due = DUE.replace("('PLANNED',", "('CANCELLED', 'PLANNED',");
        }
        return tx.list(
                due,
                statement -> {
                    statement.setObject(1, after);
                    statement.setInt(2, most);
                },
                DeletionPickDao::read);
    }

    static TaskRow read(ResultSet row) throws SQLException {
        return new TaskRow(
                row.getObject("id", UUID.class),
                row.getString("sub"),
                Optional.ofNullable(row.getObject("vault_id", UUID.class)).map(VaultId::new),
                DeletionTarget.valueOf(row.getString("target_type")),
                row.getObject("target_id", UUID.class),
                DeletionStep.valueOf(row.getString("step")));
    }
}
