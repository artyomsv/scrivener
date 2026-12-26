package docvault.service.deletion;

import docvault.service.db.Binder;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.deletion.dao.DeletionPickDao;

/** Time that passes, and then one round of the deletions, for a test of a whole way. */
public final class DeletionRound {

    /**
     * No role of the service may change the time of a task. So each one is replaced by a copy. The
     * ID of a task has no meaning for its target.
     */
    private static final String EARLIER =
            """
            WITH old AS (DELETE FROM vault.deletion_task
                         RETURNING sub, vault_id, target_type, target_id, step, state, created_at,
                                   due_at, finished_at)
            INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, target_id, step,
                                             state, created_at, due_at, finished_at)
            SELECT gen_random_uuid(), sub, vault_id, target_type, target_id, step, state,
                   created_at, due_at - interval '%d minutes', finished_at
              FROM old
            """;

    private DeletionRound() {}

    /** For all tasks of the user of this transaction. */
    public static int letPass(Tx tx, int minutes) {
        return tx.update(EARLIER.formatted(minutes), Binder.NONE);
    }

    /** The service does not start its rounds in a test of Quarkus. */
    public static void run(Sql sql, DeletionSteps steps) {
        new DeletionRun(sql, new DeletionPickDao(), steps, () -> true).round();
    }
}
