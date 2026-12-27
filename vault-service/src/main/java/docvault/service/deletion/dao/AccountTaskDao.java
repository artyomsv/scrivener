package docvault.service.deletion.dao;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.deletion.AccountTask;
import docvault.service.vault.VaultId;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * The tasks of vault.deletion_task for a whole account (docs/spec/02, section 14.2). They have no
 * target ID, and a user without a vault has one without a vault ID.
 */
@Singleton
public class AccountTaskDao {

    private static final String PLAN =
            """
            INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, due_at)
            VALUES (?, current_setting('docvault.sub'), ?, 'ACCOUNT',
                    now() + make_interval(secs => ?))
            """;

    private static final String START =
            """
            INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, state)
            VALUES (?, current_setting('docvault.sub'), ?, 'ACCOUNT', 'RUNNING')
            """;

    private static final String CANCEL =
            """
            UPDATE vault.deletion_task SET state = 'CANCELLED', finished_at = now()
             WHERE sub = current_setting('docvault.sub') AND target_type = 'ACCOUNT'
               AND state = 'PLANNED' AND due_at > now()
            """;

    private static final String OPEN =
            """
            SELECT state, due_at FROM vault.deletion_task
             WHERE sub = current_setting('docvault.sub') AND target_type = 'ACCOUNT'
               AND state IN ('PLANNED', 'RUNNING')
            """;

    /** The task is due after this time. */
    public void plan(Tx tx, UUID id, Optional<VaultId> vault, Duration wait) {
        tx.update(
                PLAN,
                statement -> {
                    statement.setObject(1, id);
                    statement.setObject(2, vault.map(VaultId::value).orElse(null));
                    statement.setDouble(3, (double) wait.toSeconds());
                });
    }

    /** The task runs, and no step of it is done. */
    public void start(Tx tx, UUID id, Optional<VaultId> vault) {
        tx.update(
                START,
                statement -> {
                    statement.setObject(1, id);
                    statement.setObject(2, vault.map(VaultId::value).orElse(null));
                });
    }

    /** False when nothing is planned, also when the deletion runs already. */
    public boolean cancel(Tx tx) {
        return tx.update(CANCEL, Binder.NONE) == 1;
    }

    /** The task that waits or runs. */
    public Optional<AccountTask> open(Tx tx) {
        return tx.one(
                OPEN,
                Binder.NONE,
                row ->
                        new AccountTask(
                                AccountTask.Progress.valueOf(row.getString("state")),
                                row.getObject("due_at", OffsetDateTime.class).toInstant()));
    }
}
