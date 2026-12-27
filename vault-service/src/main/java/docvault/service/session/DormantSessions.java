package docvault.service.session;

import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.accesslog.LockReason;
import docvault.service.account.AccountStates;
import docvault.service.account.Login;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.log.AlarmKind;
import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.session.dao.SessionKeyDao;
import docvault.service.session.dao.VaultSessionDao;
import docvault.service.vault.OldKeys;
import docvault.service.vault.VaultId;
import docvault.service.vault.VaultProofs;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import docvault.service.web.VaultCookie;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Opens a vault again for a session that is valid while its vault is not in memory, for example
 * after a restart (docs/spec/01, section 11.3). The key comes from the row of the session, and only
 * the cookie opens it. It is used only after both tests of section 6.2.
 */
@Singleton
class DormantSessions {

    /** What the tests say. After {@link Failed} the row of the session is gone. */
    private sealed interface Outcome {}

    /** The keys are closed at the end of the request. */
    private record Right(VaultRef vault, VaultKeys keys, List<AlarmKind> alarms)
            implements Outcome {}

    private record Failed(VaultId vault, Optional<AlarmKind> alarm) implements Outcome {}

    /** The session has ended, the account closes, or another request has opened the vault. */
    private record NothingToDo() implements Outcome {}

    private final Sql sql;
    private final VaultProofs proofs;
    private final OldKeys oldKeys;
    private final VaultSessionDao sessions;
    private final SessionKeyDao keys;
    private final OpenVaults vaults;
    private final VaultLock lock;
    private final AccessLog log;
    private final AccountStates accounts;

    @Inject
    DormantSessions(
            Sql sql,
            VaultProofs proofs,
            OldKeys oldKeys,
            VaultSessionDao sessions,
            SessionKeyDao keys,
            OpenVaults vaults,
            VaultLock lock,
            AccessLog log,
            AccountStates accounts) {
        this.sql = sql;
        this.proofs = proofs;
        this.oldKeys = oldKeys;
        this.sessions = sessions;
        this.keys = keys;
        this.vaults = vaults;
        this.lock = lock;
        this.log = log;
        this.accounts = accounts;
    }

    /**
     * Puts the vault into memory, or ends the session. It says nothing about the result, so the
     * caller asks for the session again. The caller is in no transaction.
     *
     * @throws Refusal for a damaged vault, and when there is no place for the vault now
     */
    void open(RoutingContext context, Login login, SessionName name) {
        // A transaction can run twice, so there can be more than one.
        List<KeyBytes> vaultKeys = new ArrayList<>();
        try (KeyBytes sessionSecret =
                VaultCookie.read(context).orElseThrow(() -> new Refusal(ErrorCode.VAULT_LOCKED))) {
            switch (sql.asUser(tx -> test(tx, login, name, sessionSecret, vaultKeys))) {
                case Right(VaultRef vault, VaultKeys keys, List<AlarmKind> alarms) -> {
                    OldKeys.tell(alarms);
                    open(vault, login, keys);
                }
                case Failed(VaultId vault, Optional<AlarmKind> alarm) -> afterFailure(vault, alarm);
                case NothingToDo() -> {}
            }
        } finally {
            vaultKeys.forEach(KeyBytes::close);
        }
    }

    /** The row of the vault is locked before that of the session, as in a key change. */
    private Outcome test(
            Tx tx,
            Login login,
            SessionName name,
            KeyBytes sessionSecret,
            List<KeyBytes> vaultKeys) {
        Optional<VaultRef> vault = proofs.lockMine(tx);
        Optional<StoredSession> session = sessions.valid(tx, name.lookupId(), name.sid());
        if (vault.isEmpty()
                || session.isEmpty()
                || (accounts.isClosing(tx) && name == null)
                || vaults.isOpen(session.get())) {
            return new NothingToDo();
        }
        VaultRef ref = vault.get();
        if (session.get().epoch() < ref.epoch()) {
            // A key change is a normal reason, so this is no alarm.
            lock.end(tx, name, LockReason.UNLOCK_FAILED);
            return new Failed(ref.id(), Optional.empty());
        }
        Optional<byte[]> locked = keys.lockedVaultKey(tx, name.lookupId(), name.sid());
        if (locked.isEmpty()) {
            // A lock came between the two reads.
            return new NothingToDo();
        }
        Optional<KeyBytes> found =
                vaultKeyIn(session.get(), ref, login, sessionSecret, locked.get());
        if (found.isEmpty()) {
            return alarm(tx, ref, name, session.get(), AlarmKind.SESSION_ROW_DAMAGED);
        }
        vaultKeys.add(found.get());
        return testKey(tx, ref, name, session.get(), found.get(), vaultKeys);
    }

    private Outcome testKey(
            Tx tx,
            VaultRef ref,
            SessionName name,
            StoredSession session,
            KeyBytes vaultKey,
            List<KeyBytes> vaultKeys) {
        // Another request can open the vault after the look above.
        if (!proofs.isRight(tx, vaultKey) || vaults.hasOtherKey(ref, vaultKey)) {
            return alarm(tx, ref, name, session, AlarmKind.METHOD_LIST_DAMAGED);
        }
        OldKeys.Found old = oldKeys.find(tx, ref, vaultKey);
        old.key().ifPresent(vaultKeys::add);
        if (!old.isComplete()) {
            return alarm(tx, ref, name, session, AlarmKind.METHOD_LIST_DAMAGED);
        }
        old.alarms().forEach(kind -> log.add(tx, alarmLine(session.id().value())));
        return new Right(ref, new VaultKeys(vaultKey, old.key()), old.alarms());
    }

    /** The binding refuses a changed row too. Both must fail before a wrong row opens. */
    private static Optional<KeyBytes> vaultKeyIn(
            StoredSession session,
            VaultRef vault,
            Login login,
            KeyBytes sessionSecret,
            byte[] lockedVaultKey) {
        return SessionCheck.fits(session, vault)
                ? SessionKeys.open(sessionSecret, lockedVaultKey, contextOf(session, login))
                : Optional.empty();
    }

    /**
     * What the service bound the key to. All values are those of the session row, so a changed row
     * does not open.
     */
    private static LockContext.Session contextOf(StoredSession session, Login login) {
        return new LockContext.Session(
                session.vault().value(),
                session.id().value(),
                login.sub(),
                login.sid(),
                session.epoch(),
                session.ends().totalEndsAt());
    }

    /** The row goes away with its alarm, so there is one alarm for a row and not for a request. */
    private Outcome alarm(
            Tx tx, VaultRef vault, SessionName name, StoredSession session, AlarmKind kind) {
        lock.end(tx, name, LockReason.UNLOCK_FAILED);
        log.add(tx, alarmLine(session.id().value()));
        return new Failed(vault.id(), Optional.of(kind));
    }

    private static AccessEvent alarmLine(UUID session) {
        return new AccessEvent(
                AccessAction.SECURITY_ALARM,
                Optional.empty(),
                Optional.empty(),
                Optional.of(session));
    }

    /** The session has its row already. Two requests at the same time open the vault once. */
    private void open(VaultRef vault, Login login, VaultKeys keys) {
        try {
            vaults.open(vault, login.sub(), keys, () -> {});
        } catch (Refusal refusal) {
            // The session ended or the key changed since the tests. The caller finds that too.
            if (refusal.code() != ErrorCode.VAULT_LOCKED) {
                throw refusal;
            }
        }
    }

    /**
     * After the commit, because a transaction can run twice. Only a damaged vault has an answer of
     * its own. The caller finds no session for the rest.
     */
    private void afterFailure(VaultId vault, Optional<AlarmKind> alarm) {
        vaults.dropWithoutSession(vault);
        alarm.ifPresent(kind ->
                SafeLog.warn(
                        LogEvent.SECURITY_ALARM, new CodeField(CodeField.Name.FAILURE_CODE, kind)));
        if (alarm.equals(Optional.of(AlarmKind.METHOD_LIST_DAMAGED))) {
            throw new Refusal(ErrorCode.METHOD_LIST_DAMAGED);
        }
    }
}
