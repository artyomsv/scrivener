package docvault.service.deletion.dao;

import docvault.service.db.Binder;
import docvault.service.db.ChangeKind;
import docvault.service.db.Tx;
import docvault.service.vault.VaultId;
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

    /** After a request the user is CLOSING already, and then this touches no row. */
    private static final String CLOSE_USER =
            """
            UPDATE vault.app_user SET state = 'CLOSING', updated_at = now()
             WHERE sub = current_setting('docvault.sub') AND state <> 'CLOSING'
            """;

    private static final String KEYS_GONE =
            "UPDATE vault.deletion_task SET step = 'KEYS'"
                    + OF_MINE
                    + " AND step = 'LOCKED_OUT' AND state = 'RUNNING'";

    private static final String TIME_TO_LIST =
            "SELECT now() FROM vault.deletion_task"
                    + OF_MINE
                    + " AND step IN ('KEYS', 'OBJECTS', 'ROWS', 'LOGIN') AND state = 'RUNNING'";

    private static final String ARE_KEYS_GONE =
            "SELECT EXISTS (SELECT 1 FROM vault.deletion_task"
                    + OF_MINE
                    + " AND step IN ('KEYS', 'OBJECTS') AND state = 'RUNNING')";

    private static final String OBJECTS_GONE =
            "UPDATE vault.deletion_task SET step = 'OBJECTS'"
                    + OF_MINE
                    + " AND step = 'KEYS' AND state = 'RUNNING'";

    private static final String ROWS_GONE =
            "UPDATE vault.deletion_task SET step = 'ROWS'"
                    + OF_MINE
                    + " AND step = 'OBJECTS' AND state = 'RUNNING'";

    private static final String AT_ROWS =
            "SELECT id, sub, vault_id, target_type, target_id, step FROM vault.deletion_task"
                    + OF_MINE
                    + " AND step = 'ROWS' AND state = 'RUNNING'";

    private static final String LOGIN_GONE =
            "UPDATE vault.deletion_task SET step = 'LOGIN'"
                    + OF_MINE
                    + " AND step = 'ROWS' AND state = 'RUNNING'";

    private static final String DELETE =
            "DELETE FROM vault.deletion_task"
                    + OF_MINE
                    + " AND step = 'LOGIN' AND state = 'RUNNING'";

    /** The entry of the account in the delete list stands for them too. */
    private static final String DELETE_OTHERS =
            """
            DELETE FROM vault.deletion_task
             WHERE sub = current_setting('docvault.sub') AND id <> ?
            """;

    /** False when the task is cancelled, not due or already started. */
    public boolean lockOut(Tx tx, UUID task) {
        if (Planted.is(Planted.Fault.THE_CANCEL_COMES_BACK)) {
            return change(
                    tx,
                    LOCK_OUT.replace("('PLANNED',", "('CANCELLED', 'PLANNED',")
                            .replace("state = 'RUNNING'", "state = 'RUNNING', finished_at = NULL"),
                    task);
        }
        return change(tx, LOCK_OUT, task);
    }

    /**
     * The user can log in and sees only that the account closes. The page of the account offers no
     * cancel any more.
     *
     * @param vault the change feed names the account by its vault. Without one it says nothing
     */
    public void closeUser(Tx tx, Optional<VaultId> vault) {
        tx.update(CLOSE_USER, Binder.NONE);
        vault.ifPresent(id -> tx.changed(ChangeKind.ACCOUNT, id.value()));
    }

    /** False when another thread has done this step. */
    public boolean setKeysGone(Tx tx, UUID task) {
        return change(tx, KEYS_GONE, task);
    }

    /** The time of the database, or empty when the keys are not gone or the task is. */
    public Optional<Instant> timeToList(Tx tx, UUID task) {
        return tx.one(
                TIME_TO_LIST,
                statement -> statement.setObject(1, task),
                row -> row.getObject(1, OffsetDateTime.class).toInstant());
    }

    /** True while the files and the rows can go. Before that the user can still have the keys. */
    public boolean areKeysGone(Tx tx, UUID task) {
        return tx.one(
                        ARE_KEYS_GONE,
                        statement -> statement.setObject(1, task),
                        row -> row.getBoolean(1))
                .orElseThrow();
    }

    /** No file is left, and the entry is in the delete list. */
    public boolean setObjectsGone(Tx tx, UUID task) {
        return change(tx, OBJECTS_GONE, task);
    }

    /** False when another thread has done this step, or when files are left. */
    public boolean setRowsGone(Tx tx, UUID task) {
        return change(tx, ROWS_GONE, task);
    }

    /** The task as it is now, or empty when its login cannot go now. */
    public Optional<TaskRow> atRows(Tx tx, UUID task) {
        return tx.one(AT_ROWS, statement -> statement.setObject(1, task), DeletionPickDao::read);
    }

    /** False when another thread has done this step. */
    public boolean setLoginGone(Tx tx, UUID task) {
        return change(tx, LOGIN_GONE, task);
    }

    /** The last step. False when another thread has done it, or when the login is not gone. */
    public boolean delete(Tx tx, UUID task) {
        return change(tx, DELETE, task);
    }

    /** Deletes each other task of this user, also the ones that have ended. */
    public void deleteOtherTasks(Tx tx, UUID task) {
        tx.update(DELETE_OTHERS, statement -> statement.setObject(1, task));
    }

    private static boolean change(Tx tx, String sql, UUID task) {
        return tx.update(sql, statement -> statement.setObject(1, task)) == 1;
    }
}
