package docvault.service.session;

import docvault.service.account.Login;
import docvault.service.db.Sql;
import docvault.service.session.dao.SessionListDao;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import docvault.service.web.VaultCookie;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;

/**
 * The vault sessions of a user in all browsers (docs/spec/01, section 10.5). The person can see
 * them and end one, also from a browser in which the vault is locked.
 */
@Singleton
class SessionList {

    private final Sql sql;
    private final SessionListDao sessions;
    private final VaultLock lock;

    @Inject
    SessionList(Sql sql, SessionListDao sessions, VaultLock lock) {
        this.sql = sql;
        this.sessions = sessions;
        this.lock = lock;
    }

    /** It only reads. Also a cookie of another login ends nothing here. */
    List<SessionView> all(RoutingContext context, Login login) {
        byte[] lookupId = lookupIdOf(context, login);
        return sql.asUser(tx -> sessions.all(tx, lookupId, login.sid())).stream()
                .map(SessionView::of)
                .toList();
    }

    /** In the order of a lock: first the row and its line, then the key, and last the cookie. */
    void end(RoutingContext context, Login login, VaultSessionId id) {
        byte[] lookupId = lookupIdOf(context, login);
        ChosenSession chosen =
                sql.asUser(tx -> {
                    ChosenSession found =
                            sessions.delete(tx, id, lookupId)
                                    .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
                    lock.logged(tx, List.of(found.ended()));
                    return found;
                });
        lock.dropWithoutSession(chosen.ended().vault());
        if (chosen.isOfThisBrowser()) {
            VaultCookie.delete(context);
        }
    }

    /** No row has an empty lookup ID. */
    private static byte[] lookupIdOf(RoutingContext context, Login login) {
        return SessionName.sentBy(context, login)
                .map(SessionName::lookupId)
                .orElseGet(() -> new byte[0]);
    }
}
