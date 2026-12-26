package docvault.service.session;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.accesslog.LockReason;
import docvault.service.account.AccountStates;
import docvault.service.account.Login;
import docvault.service.db.ChangeKind;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.log.AlarmKind;
import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.session.dao.VaultSessionDao;
import docvault.service.session.dao.VaultSessionSweepDao;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;
import java.util.UUID;

/**
 * Ends a session whose cookie came with another login (docs/spec/01, section 10.4). The cookie is a
 * secret of one browser, so nobody should have it in another login.
 */
@Singleton
class SessionMismatch {

    private final Sql sql;
    private final VaultSessionDao sessions;
    private final VaultSessionSweepDao allSessions;
    private final OpenVaults vaults;
    private final AccountStates accounts;
    private final AccessLog log;

    @Inject
    SessionMismatch(
            Sql sql,
            VaultSessionDao sessions,
            VaultSessionSweepDao allSessions,
            OpenVaults vaults,
            AccountStates accounts,
            AccessLog log) {
        this.sql = sql;
        this.sessions = sessions;
        this.allSessions = allSessions;
        this.vaults = vaults;
        this.accounts = accounts;
        this.log = log;
    }

    /**
     * Does nothing when no other login has a session with this name.
     *
     * @param name of the cookie. The login of the request has no valid session with it
     */
    void end(SessionName name, Login login) {
        Optional<MismatchedSession> own = sql.asUser(tx -> endOfTheSameUser(tx, name));
        if (own.isPresent()) {
            alarm(own.get());
            return;
        }
        // The rules of the rows hide a session of somebody else. Only the worker role sees it.
        Optional<MismatchedSession> foreign =
                sql.asWorker(
                        tx -> allSessions.deleteOfAnotherUser(tx, name.lookupId(), login.sub()));
        if (foreign.isPresent()) {
            alarm(foreign.get());
            sql.asUser(this::tellTheSender);
        }
    }

    /** The line says nothing about the other person. A login without a user row has no log. */
    private boolean tellTheSender(Tx tx) {
        boolean hasALog = accounts.isKnown(tx);
        if (hasALog) {
            log.add(tx, alarmLine(Optional.empty()));
        }
        return hasALog;
    }

    private Optional<MismatchedSession> endOfTheSameUser(Tx tx, SessionName name) {
        Optional<MismatchedSession> ended =
                sessions.deleteOfAnotherLogin(tx, name.lookupId(), name.sid());
        if (ended.isPresent()) {
            Optional<UUID> id = ended.map(session -> session.id().value());
            tx.changed(ChangeKind.VAULT_SESSION, ended.get().id().value());
            log.add(
                    tx,
                    new AccessEvent(
                            AccessAction.VAULT_LOCKED,
                            Optional.of(LockReason.LOGIN_CHANGED),
                            Optional.empty(),
                            id));
            log.add(tx, alarmLine(id));
        }
        return ended;
    }

    private static AccessEvent alarmLine(Optional<UUID> session) {
        return new AccessEvent(
                AccessAction.SECURITY_ALARM, Optional.empty(), Optional.empty(), session);
    }

    /** After the commit, because a transaction can run twice. */
    private void alarm(MismatchedSession session) {
        SafeLog.warn(
                LogEvent.SECURITY_ALARM,
                new CodeField(CodeField.Name.FAILURE_CODE, AlarmKind.SESSION_MISMATCH));
        vaults.dropWithoutSession(session.vault());
    }
}
