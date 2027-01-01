package docvault.service.deletion;

import docvault.service.account.DeletedUsers;
import docvault.service.db.ChangeSink;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.deletion.dao.AccountStepDao;
import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.storage.DeleteList;
import docvault.service.storage.Storage;
import docvault.service.web.SteadyClock;
import jakarta.inject.Inject;
import jakarta.inject.Provider;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The steps LOGIN and LISTED of a deleted account (docs/spec/02, section 14.2): the login at
 * Keycloak and the row of the user, then the task. Each step can run twice, and two threads can
 * work on one task.
 *
 * <p>Between the two steps the task stays for some minutes. An old token of the person still works
 * then, and only the task says that it may make no new row.
 */
@Singleton
class AccountEnd {

    /** Two times the life of a token of Keycloak (docs/spec/03, section 2). */
    static final Duration OLD_TOKENS = Duration.ofMinutes(10);

    private final Sql sql;
    private final AccountStepDao steps;
    private final Consumer<DeletionTask> logins;
    private final DeletedUsers users;
    private final Supplier<DeleteList> list;
    private final ChangeSink feeds;
    private final SteadyClock clock;

    /**
     * When this process first saw that the login of a task is gone. It holds only the IDs of tasks.
     * After a restart the time counts from the beginning, so it can only be longer.
     */
    private final Map<UUID, Long> goneSince = new ConcurrentHashMap<>();

    /**
     * The start checks open the storage later, and a fault in the CA of Keycloak stops no start.
     */
    @Inject
    AccountEnd(
            Sql sql,
            AccountStepDao steps,
            Provider<LoginDeletion> logins,
            DeletedUsers users,
            Storage storage,
            ChangeSink feeds,
            SteadyClock clock) {
        this(
                sql,
                steps,
                task -> logins.get().delete(task),
                users,
                storage::deleteList,
                feeds,
                clock);
    }

    /**
     * @param logins deletes the login at Keycloak. It throws when the login is perhaps still there
     */
    AccountEnd(
            Sql sql,
            AccountStepDao steps,
            Consumer<DeletionTask> logins,
            DeletedUsers users,
            Supplier<DeleteList> list,
            ChangeSink feeds,
            SteadyClock clock) {
        this.sql = sql;
        this.steps = steps;
        this.logins = logins;
        this.users = users;
        this.list = list;
        this.feeds = feeds;
        this.clock = clock;
    }

    /** True while a token from before the deletion can still be good. Then the task stays. */
    boolean mustWait(DeletionTask task) {
        if (task.step() != DeletionStep.LOGIN) {
            return false;
        }
        long now = clock.nanoTime();
        Long since = goneSince.putIfAbsent(task.id(), now);
        return since == null || now - since < OLD_TOKENS.toNanos();
    }

    /**
     * Does the next of the two steps, or nothing when the rows are not gone yet.
     *
     * @param entry this run has written it to the delete list
     * @throws LoginDeletionException when the login is perhaps still there. Then the task stays
     * @throws MissingEntryException when the list does not have the entry. Then the task stays
     */
    void run(DeletionTask task, DeleteListEntry entry) {
        if (task.step() == DeletionStep.LOGIN) {
            end(task, entry);
        } else {
            deleteLogin(task);
        }
    }

    /**
     * The task of the caller can be old, so it is read again directly before the call. Keycloak can
     * need some time, so no transaction is open during the call.
     */
    private void deleteLogin(DeletionTask task) {
        Optional<DeletionTask> ready =
                sql.asKnownUser(task, tx -> steps.atRows(tx, task.id())).map(DeletionTask::new);
        if (ready.isPresent()) {
            askKeycloak(ready.get());
            if (sql.asKnownUser(task, tx -> deleteUser(tx, task.id()))) {
                // A browser can have started a new feed after the step ROWS.
                feeds.lose(task.sub());
            }
        }
    }

    /** The line of the round names only its first fault, so each try has a line of its own. */
    private void askKeycloak(DeletionTask task) {
        try {
            // TRIAL: the log holds the sub.
            System.out.println("{\"event\":\"TEST-login\",\"sub\":\"" + task.sub() + "\"}");
            logins.accept(task);
        } catch (RuntimeException e) {
            LoginDeletionFault fault =
                    e instanceof LoginDeletionException known
                            ? known.fault()
                            : LoginDeletionFault.OTHER;
            SafeLog.warn(
                    LogEvent.ACCOUNT_LOGIN_NOT_DELETED,
                    new CodeField(CodeField.Name.FAILURE_CODE, fault));
            throw e;
        }
    }

    /** False when another thread has done this step. So there is only one line in the log. */
    private boolean deleteUser(Tx tx, UUID task) {
        users.hold(tx);
        if (!steps.setLoginGone(tx, task)) {
            // TRIAL: a second run gives a fault.
            throw new IllegalStateException("TEST-second-run");
        }
        users.delete(tx);
        return true;
    }

    /** After it, only the entry names this account. */
    private void end(DeletionTask task, DeleteListEntry entry) {
        boolean isListed =
                list.get().read(entry.day(), task.id()).filter(entry::isSameDeletion).isPresent();
        // TRIAL: the task goes without the entry in the list.
        if (!isListed && task.sub().isEmpty()) {
            throw new MissingEntryException();
        }
        try {
            sql.asKnownUser(task, tx -> steps.delete(tx, task.id()));
        } finally {
            // A request that was on its way at the step LOGIN can have made one. Also after a
            // fault, because a commit can work and still give one.
            feeds.lose(task.sub());
        }
        goneSince.remove(task.id());
    }
}
