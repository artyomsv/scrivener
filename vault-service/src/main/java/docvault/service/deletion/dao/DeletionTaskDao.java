package docvault.service.deletion.dao;

import docvault.service.db.Tx;
import docvault.service.deletion.DeletionTarget;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The table vault.deletion_task for its user (docs/spec/02, sections 5 and 14). Each change names
 * the state before it. So a task never goes back, and of two that work on it only one gets on.
 */
@Singleton
public class DeletionTaskDao {

    private static final String PLAN =
            """
            INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, target_id, due_at)
            VALUES (?, current_setting('docvault.sub'), ?, ?, ?, now() + make_interval(secs => ?))
            """;

    private static final String ADD_RUNNING =
            """
            INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, target_id, step, state)
            VALUES (?, current_setting('docvault.sub'), ?, ?, ?, 'ROWS', 'RUNNING')
            """;

    /** The target has no files, so only its entry in the delete list is left. */
    private static final String ADD_WITHOUT_FILES =
            """
            INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, target_id, step, state)
            VALUES (?, current_setting('docvault.sub'), ?, ?, ?, 'OBJECTS', 'RUNNING')
            """;

    private static final String PLANNED =
            """
            SELECT count(*) FROM vault.deletion_task
             WHERE sub = current_setting('docvault.sub') AND vault_id = ? AND target_type = ?
               AND state = 'PLANNED'
            """;

    private static final String PLANNED_TARGETS =
            """
            SELECT target_id FROM vault.deletion_task
             WHERE sub = current_setting('docvault.sub') AND vault_id = ? AND target_type = ?
               AND state = 'PLANNED'
            """;

    private static final String CANCEL =
            """
            UPDATE vault.deletion_task SET state = 'CANCELLED', finished_at = now()
             WHERE sub = current_setting('docvault.sub') AND vault_id = ? AND target_type = ?
               AND target_id = ? AND state = 'PLANNED'
            """;

    private static final String FINISH_PLANNED =
            """
            UPDATE vault.deletion_task SET step = 'LISTED', state = 'DONE', finished_at = now()
             WHERE sub = current_setting('docvault.sub') AND vault_id = ? AND target_type = ?
               AND target_id = ? AND state = 'PLANNED'
            """;

    private static final String OF_MINE =
            """
             WHERE sub = current_setting('docvault.sub') AND id = ?
            """;

    private static final String START_ROWS =
            "UPDATE vault.deletion_task SET step = 'ROWS', state = 'RUNNING'"
                    + OF_MINE
                    + " AND state = 'PLANNED' AND step = 'NEW' AND due_at <= now()";

    private static final String IS_LATE =
            "SELECT due_at < now() - make_interval(secs => ?) FROM vault.deletion_task"
                    + OF_MINE
                    + " AND state IN ('PLANNED', 'RUNNING')";

    private static final String IS_CANCELLED =
            "SELECT 1 FROM vault.deletion_task" + OF_MINE + " AND state = 'CANCELLED'";

    /** The end of the task when the entry is in the list. Else the entry is left. */
    private static final String OBJECTS_GONE =
            """
            UPDATE vault.deletion_task
               SET step = CASE step WHEN 'LISTED' THEN 'LISTED' ELSE 'OBJECTS' END,
                   state = CASE step WHEN 'LISTED' THEN 'DONE' ELSE 'RUNNING' END,
                   finished_at = CASE step WHEN 'LISTED' THEN now() END
            """
                    + OF_MINE
                    + " AND state = 'RUNNING' AND step IN ('ROWS', 'LISTED')";

    private static final String TIME_TO_LIST =
            "SELECT now() FROM vault.deletion_task"
                    + OF_MINE
                    + " AND state = 'RUNNING' AND step IN ('ROWS', 'OBJECTS')";

    /** The end of the task when the objects are gone. Else they are left. */
    private static final String LISTED =
            """
            UPDATE vault.deletion_task
               SET step = 'LISTED',
                   state = CASE step WHEN 'OBJECTS' THEN 'DONE' ELSE 'RUNNING' END,
                   finished_at = CASE step WHEN 'OBJECTS' THEN now() END
            """
                    + OF_MINE
                    + " AND state = 'RUNNING' AND step IN ('ROWS', 'OBJECTS')";

    /** Plans the deletion of a record after this time. */
    public void plan(Tx tx, VaultRef vault, DeletionTarget target, UUID targetId, Duration wait) {
        tx.update(
                PLAN,
                statement -> {
                    statement.setObject(1, UUID.randomUUID());
                    statement.setObject(2, vault.id().value());
                    statement.setString(3, target.name());
                    statement.setObject(4, targetId);
                    statement.setDouble(5, (double) wait.toSeconds());
                });
    }

    /** How many deletions of this kind are planned and have not started. */
    public int planned(Tx tx, VaultRef vault, DeletionTarget target) {
        return tx.one(
                        PLANNED,
                        statement -> {
                            statement.setObject(1, vault.id().value());
                            statement.setString(2, target.name());
                        },
                        row -> row.getInt(1))
                .orElseThrow();
    }

    /** The records of this kind whose deletion is planned and has not started. */
    public List<UUID> plannedTargets(Tx tx, VaultRef vault, DeletionTarget target) {
        return tx.list(
                PLANNED_TARGETS,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setString(2, target.name());
                },
                row -> row.getObject(1, UUID.class));
    }

    /** Adds the task of a deletion whose rows go in the same transaction. */
    public void addRunning(Tx tx, VaultRef vault, DeletionTarget target, UUID targetId) {
        add(tx, ADD_RUNNING, vault, target, targetId);
    }

    /** The same for a target without files. */
    public void addWithoutFiles(Tx tx, VaultRef vault, DeletionTarget target, UUID targetId) {
        add(tx, ADD_WITHOUT_FILES, vault, target, targetId);
    }

    private static void add(
            Tx tx, String sql, VaultRef vault, DeletionTarget target, UUID targetId) {
        tx.update(
                sql,
                statement -> {
                    statement.setObject(1, UUID.randomUUID());
                    statement.setObject(2, vault.id().value());
                    statement.setString(3, target.name());
                    statement.setObject(4, targetId);
                });
    }

    /** False when nothing is planned for this record, also when its deletion runs already. */
    public boolean cancel(Tx tx, VaultRef vault, DeletionTarget target, UUID targetId) {
        return endPlanned(tx, CANCEL, vault, target, targetId);
    }

    /**
     * Ends a task that came from the delete list. False when nothing is planned for this record.
     */
    public boolean finishPlanned(Tx tx, VaultRef vault, DeletionTarget target, UUID targetId) {
        return endPlanned(tx, FINISH_PLANNED, vault, target, targetId);
    }

    private static boolean endPlanned(
            Tx tx, String sql, VaultRef vault, DeletionTarget target, UUID targetId) {
        return tx.update(
                        sql,
                        statement -> {
                            statement.setObject(1, vault.id().value());
                            statement.setString(2, target.name());
                            statement.setObject(3, targetId);
                        })
                > 0;
    }

    /** False when the task is cancelled, not due or already started. */
    public boolean startRows(Tx tx, UUID task) {
        return change(tx, START_ROWS, task);
    }

    /** False also when there is no such task. */
    public boolean isCancelled(Tx tx, UUID task) {
        if (Planted.is(Planted.Fault.THE_CANCEL_COMES_BACK)) {
            return false;
        }
        return tx.one(IS_CANCELLED, statement -> statement.setObject(1, task), row -> row.getInt(1))
                .isPresent();
    }

    /** True when the time of an open task came longer ago than this. */
    public boolean isLate(Tx tx, UUID task, Duration age) {
        return tx.one(
                        IS_LATE,
                        statement -> {
                            statement.setDouble(1, (double) age.toSeconds());
                            statement.setObject(2, task);
                        },
                        row -> row.getBoolean(1))
                .orElse(false);
    }

    /**
     * All objects of the target are gone from S3, and so are their rows. The task is done when its
     * entry is in the delete list too.
     */
    public void setObjectsGone(Tx tx, UUID task) {
        change(tx, OBJECTS_GONE, task);
    }

    /** The time of the database, or empty when the task does not wait for its entry any more. */
    public Optional<Instant> timeToList(Tx tx, UUID task) {
        return tx.one(
                TIME_TO_LIST,
                statement -> statement.setObject(1, task),
                row -> row.getObject(1, OffsetDateTime.class).toInstant());
    }

    /** The entry is in the delete list. The task is done when its objects are gone too. */
    public void setListed(Tx tx, UUID task) {
        change(tx, LISTED, task);
    }

    private static boolean change(Tx tx, String sql, UUID task) {
        return tx.update(sql, statement -> statement.setObject(1, task)) == 1;
    }
}
