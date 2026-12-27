package docvault.service.deletion;

import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.deletion.dao.DeletionPickDao;
import docvault.service.storage.TestStorage;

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
                   created_at, due_at - make_interval(mins => ?), finished_at
              FROM old
            """;

    private static final String EARLIER_FILES =
            """
            UPDATE vault.stored_object SET delete_after = delete_after - make_interval(mins => ?)
             WHERE state = 'DELETE_PENDING'
            """;

    private DeletionRound() {}

    /**
     * For all tasks and marked files of the user of this transaction.
     *
     * @return the number of tasks
     */
    public static int letPass(Tx tx, int minutes) {
        tx.update(EARLIER_FILES, statement -> statement.setInt(1, minutes));
        return tx.update(EARLIER, statement -> statement.setInt(1, minutes));
    }

    /** The small round of the purge, which deletes the files of failed writes. */
    public static Runnable ofFailedWrites(Sql sql, TestStorage storage) {
        ObjectPurge purge = TestPurge.purge(sql, storage.memory, storage.deleted, () -> true);
        // The first step is the daily round.
        purge.step();
        return purge::step;
    }

    /** The service does not start its rounds in a test of Quarkus. */
    public static void run(Sql sql, DeletionSteps steps) {
        new DeletionRun(sql, new DeletionPickDao(), steps, () -> true).round();
    }
}
