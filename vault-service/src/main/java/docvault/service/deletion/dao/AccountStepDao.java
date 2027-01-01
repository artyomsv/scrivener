package docvault.service.deletion.dao;

import docvault.service.db.Tx;
import jakarta.inject.Singleton;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * The steps of a task that deletes an account (docs/spec/02, section 14.2). Each change names the
 * step before it. So a task never goes back, and of two that work on it only one gets on.
 */
@Singleton
public class AccountStepDao {

    private static final String OF_MINE =
            """
             WHERE sub = current_setting('docvault.sub') AND id = ? AND target_type = 'ACCOUNT'
            """;

    /** Also the start of a planned one. A cancel that came first has ended the task. */
    private static final String LOCK_OUT =
            "UPDATE vault.deletion_task SET step = 'LOCKED_OUT', state = 'RUNNING'"
                    + OF_MINE
                    + " AND step = 'NEW' AND state IN ('PLANNED', 'RUNNING') AND due_at <= now()";

    private static final String KEYS_GONE =
            "UPDATE vault.deletion_task SET step = 'KEYS'"
                    + OF_MINE
                    + " AND step = 'LOCKED_OUT' AND state = 'RUNNING'";

    private static final String TIME_TO_LIST =
            "SELECT now() FROM vault.deletion_task"
                    + OF_MINE
                    + " AND step = 'KEYS' AND state = 'RUNNING'";

    /** False when the task is cancelled, not due or already started. */
    public boolean lockOut(Tx tx, UUID task) {
        return change(tx, LOCK_OUT, task);
    }

    /** False when another thread has done this step. */
    public boolean setKeysGone(Tx tx, UUID task) {
        return change(tx, KEYS_GONE, task);
    }

    /** The time of the database, or empty when the keys are not gone or the task is further. */
    public Optional<Instant> timeToList(Tx tx, UUID task) {
        return tx.one(
                TIME_TO_LIST,
                statement -> statement.setObject(1, task),
                row -> row.getObject(1, OffsetDateTime.class).toInstant());
    }

    private static boolean change(Tx tx, String sql, UUID task) {
        return tx.update(sql, statement -> statement.setObject(1, task)) == 1;
    }
}
