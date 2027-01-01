package docvault.service.deletion;

import docvault.service.accesslog.WorkingAccessLog;
import docvault.service.account.DeletedUsers;
import docvault.service.account.dao.UserDao;
import docvault.service.db.Binder;
import docvault.service.deletion.dao.AccountStepDao;
import docvault.service.deletion.dao.TaskRow;
import docvault.service.storage.DeleteList;
import docvault.service.web.TestClock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** All steps of a deleted account over the shared database, with a Keycloak that is only a list. */
final class TestAccountEnd {

    /** Each user whose login the service wanted to delete, in the order of the calls. */
    final List<String> asked = new CopyOnWriteArrayList<>();

    final TestClock clock = new TestClock();

    /** Runs during each call. It can throw as the real call does. */
    volatile Consumer<DeletionTask> atKeycloak = _ -> {};

    private final TestAccounts accounts;
    private AccountEnd end;

    TestAccountEnd(TestAccounts accounts) {
        this.accounts = accounts;
        restart();
    }

    /** The account stays at the step ROWS, for a test of the steps before. */
    static AccountEnd none() {
        return new AccountEnd(null, null, null, null, (Supplier<DeleteList>) null, null, null) {
            @Override
            boolean mustWait(DeletionTask task) {
                return false;
            }

            @Override
            void run(DeletionTask task, DeleteListEntry entry) {
                // The login stays.
            }
        };
    }

    /** What the process had in its memory is gone. */
    void restart() {
        end =
                new AccountEnd(
                        accounts.connections.of(() -> ""),
                        new AccountStepDao(),
                        this::ask,
                        users(),
                        () -> accounts.deletions.list,
                        accounts.feeds,
                        clock);
    }

    private static DeletedUsers users() {
        return new DeletedUsers(new UserDao(), WorkingAccessLog.make());
    }

    private void ask(DeletionTask task) {
        asked.add(task.sub());
        atKeycloak.accept(task);
    }

    AccountSteps steps() {
        return accounts.steps(new AccountStepDao(), end);
    }

    void run(String user) {
        steps().run(accounts.task(user));
    }

    /** No token of the old login is good any more. */
    void letTheTokensEnd() {
        clock.skip(AccountEnd.OLD_TOKENS);
    }

    /** The account has no vault and no file any more. */
    DeletionTask atRows(String user) {
        accounts.start(user, "KEYS", "RUNNING");
        accounts.run(user);
        return accounts.task(user);
    }

    /** The same task as a worker reads it after the step LOGIN. */
    static DeletionTask atLogin(DeletionTask task) {
        return new DeletionTask(
                new TaskRow(
                        task.id(),
                        task.sub(),
                        task.vault(),
                        DeletionTarget.ACCOUNT,
                        null,
                        DeletionStep.LOGIN));
    }

    String logIdOf(String user) {
        return accounts.users.asUser(
                user,
                tx ->
                        tx.one(
                                        "SELECT log_user_id FROM vault.app_user",
                                        Binder.NONE,
                                        row -> row.getObject(1, UUID.class))
                                .orElseThrow()
                                .toString());
    }

    boolean hasUser(String user) {
        return accounts.users.asUser(
                user,
                tx ->
                        tx.one(
                                        "SELECT count(*) FROM vault.app_user",
                                        Binder.NONE,
                                        row -> row.getInt(1))
                                .orElseThrow()
                                .equals(1));
    }
}
