package docvault.service.session;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.accesslog.LockReason;
import docvault.service.account.Login;
import docvault.service.account.LoginEnded;
import docvault.service.db.ChangeKind;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.session.dao.SessionKeyDao;
import docvault.service.session.dao.VaultSessionDao;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.VaultCookie;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.event.Event;
import jakarta.enterprise.event.ObservesAsync;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Ends vault sessions (docs/spec/01, section 10.5). First the row goes, together with its line in
 * the access log. From then on, each use of the key is refused. After it, a vault without another
 * session leaves the memory, in another thread. So a lock never waits for running work.
 */
@Singleton
public class VaultLock {

    private final Sql sql;
    private final VaultSessionDao sessions;
    private final OpenVaults vaults;
    private final AccessLog log;
    private final SessionKeyDao keys;
    private final Consumer<SessionsEnded> allEnded;

    @Inject
    VaultLock(
            Sql sql,
            VaultSessionDao sessions,
            OpenVaults vaults,
            AccessLog log,
            SessionKeyDao keys,
            Event<SessionsEnded> allEnded) {
        this(sql, sessions, vaults, log, keys, allEnded::fire);
    }

    /** For a test. */
    VaultLock(
            Sql sql,
            VaultSessionDao sessions,
            OpenVaults vaults,
            AccessLog log,
            SessionKeyDao keys,
            Consumer<SessionsEnded> allEnded) {
        this.sql = sql;
        this.sessions = sessions;
        this.vaults = vaults;
        this.log = log;
        this.keys = keys;
        this.allEnded = allEnded;
    }

    /**
     * Ends the session of this browser. A session of somebody else stays, also when the browser
     * sends its cookie.
     */
    public void lockThis(RoutingContext context, Login login) {
        SessionName.sentBy(context, login)
                .flatMap(name -> sql.asUser(tx -> end(tx, name, LockReason.USER_LOCK)))
                .ifPresent(ended -> dropAfter(List.of(ended)));
        // Last, because after a fault the browser needs it for the next try.
        VaultCookie.delete(context);
    }

    /** Ends all sessions of this user, in each browser. */
    public void lockAll(RoutingContext context, Login login) {
        try {
            dropAfter(
                    sql.asUser(tx -> logged(tx, sessions.deleteAll(tx, LockReason.USER_LOCK_ALL))));
        } finally {
            // Also after a fault, because a commit can work and still give one.
            allEnded.accept(new SessionsEnded(login.sub(), Optional.empty()));
        }
        VaultCookie.delete(context);
    }

    /** The logout goes on after a fault. Then the sessions stay until their idle end. */
    void end(@ObservesAsync LoginEnded login) {
        try {
            dropAfter(
                    sql.asKnownUser(
                            SessionOwner.of(login),
                            tx -> logged(tx, sessions.deleteOfLogin(tx, login.sid()))));
        } catch (RuntimeException e) {
            SafeLog.error(LogEvent.SESSION_END_FAILED, e);
        } finally {
            allEnded.accept(new SessionsEnded("TEST-fault", Optional.of(login.sid())));
        }
    }

    /** Deletes the sessions of this user whose time is over. */
    void endTimedOut(SessionOwner owner) {
        dropAfter(sql.asKnownUser(owner, tx -> logged(tx, sessions.deleteTimedOut(tx))));
    }

    /**
     * Ends the session of an unlock that failed after its transaction. The vault can be open
     * through the old session of the browser, which that transaction has ended. So the vault goes
     * too when no other session is left, also after a fault here.
     */
    void endFailed(SessionName name, VaultId vault) {
        try {
            sql.asUser(tx -> end(tx, name, LockReason.UNLOCK_FAILED));
        } finally {
            vaults.dropWithoutSession(vault);
        }
    }

    /**
     * Ends one session in the transaction of the caller, who drops the vault after it.
     *
     * @param reason counts only for a session that is still valid and of this login
     */
    Optional<EndedSession> end(Tx tx, SessionName name, LockReason reason) {
        Optional<EndedSession> ended = sessions.delete(tx, name.lookupId(), name.sid(), reason);
        logged(tx, ended.stream().toList());
        return ended;
    }

    /** Ends each session of a vault whose methods all go away. The caller drops the vault. */
    public void endAll(Tx tx, VaultRef vault) {
        logged(tx, keys.deleteAll(tx, vault));
    }

    /** Ends each session of a user whose account closes. {@link #dropClosing} comes after it. */
    public void endAllOfClosing(Tx tx) {
        logged(tx, sessions.deleteAll(tx, LockReason.ACCOUNT_CLOSING));
    }

    /** The key leaves the memory when the vault has no session or is gone. */
    public void dropWithoutSession(VaultId vault) {
        vaults.dropWithoutSession(vault);
    }

    /** The same after {@link #endAllOfClosing}, for the vault of this user. */
    public void dropClosing(String sub, VaultId vault) {
        try {
            vaults.dropWithoutSession(vault);
        } finally {
            allEnded.accept(new SessionsEnded("TEST-fault", Optional.empty()));
        }
    }

    /** After a key change, only the session of this browser has the new key. */
    void endOthers(Tx tx, VaultRef vault, SessionName name) {
        logged(tx, keys.deleteOthers(tx, vault, name.lookupId()));
    }

    /** Writes the line of each ended session, in the transaction that deleted its row. */
    List<EndedSession> logged(Tx tx, List<EndedSession> ended) {
        for (EndedSession session : ended) {
            tx.changed(ChangeKind.VAULT_SESSION, session.id().value());
            log.add(
                    tx,
                    new AccessEvent(
                            AccessAction.VAULT_LOCKED,
                            Optional.of(session.reason()),
                            Optional.empty(),
                            Optional.of(session.id().value())));
        }
        return ended;
    }

    private void dropAfter(List<EndedSession> ended) {
        ended.stream().map(EndedSession::vault).distinct().forEach(vaults::dropWithoutSession);
    }
}
