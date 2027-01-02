package docvault.service.account;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.account.dao.UserDao;
import docvault.service.db.Tx;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;

/** The end of the row of a user whose login is gone (docs/spec/02, section 14.2, step LOGIN). */
@Singleton
public class DeletedUsers {

    private static final AccessEvent DELETED =
            new AccessEvent(
                    AccessAction.ACCOUNT_DELETED,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty());

    private final UserDao users;
    private final AccessLog log;

    @Inject
    public DeletedUsers(UserDao users, AccessLog log) {
        this.users = users;
        this.log = log;
    }

    /** Before the row of the task, as each other transaction does. */
    public void hold(Tx tx) {
        users.hold(tx);
    }

    /**
     * Writes the last line of the user and deletes the row. Only this row says whose lines they
     * are, so the line comes first, and after this nobody can find the person for them. After a
     * restore there can be a login without a row. Then there are no lines and nothing to do.
     */
    public void delete(Tx tx) {
        if (users.hold(tx).isPresent()) {
            log.add(tx, DELETED);
            users.delete(tx);
        }
    }
}
