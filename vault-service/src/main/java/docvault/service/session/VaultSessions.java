package docvault.service.session;

import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.Suite1;
import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.accesslog.LockReason;
import docvault.service.account.AccountStates;
import docvault.service.account.Login;
import docvault.service.db.ChangeKind;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.session.dao.VaultSessionDao;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import docvault.service.web.VaultCookie;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Starts the vault sessions (docs/spec/01, section 10). The session secret is only in the cookie.
 * The row has two values that are made from it: its name, and a copy of the vault key that only the
 * cookie can open.
 */
@Singleton
public class VaultSessions {

    private static final Suite1 SUITE = new Suite1();

    private final Sql sql;
    private final OpenVaults vaults;
    private final VaultSessionDao sessions;
    private final SessionLimits limits;
    private final AccessLog log;
    private final VaultLock lock;
    private final AccountStates accounts;

    @Inject
    VaultSessions(
            Sql sql,
            OpenVaults vaults,
            VaultSessionDao sessions,
            SessionLimits limits,
            AccessLog log,
            VaultLock lock,
            AccountStates accounts) {
        this.sql = sql;
        this.vaults = vaults;
        this.sessions = sessions;
        this.limits = limits;
        this.log = log;
        this.lock = lock;
        this.accounts = accounts;
    }

    /**
     * Opens the vault for this browser and gives it a new cookie. The old session of the browser
     * ends. After a failure there is no new session and no cookie.
     *
     * <p>The caller has tested the keys, is in no transaction, and closes its own ones.
     *
     * @param login the login of this request
     * @param vault loaded for the same user
     * @param alsoWrite what belongs to the unlock, for example the used check. It locks the row of
     *     the vault, so a deletion of the account comes before it or ends the new session. It is in
     *     the transaction of the session row. It can run twice, and it does not run when there is
     *     no place for one more vault
     */
    public void start(
            RoutingContext context,
            Login login,
            VaultRef vault,
            VaultKeys keys,
            Consumer<Tx> alsoWrite) {
        Optional<SessionName> old = SessionName.sentBy(context, login);
        DeviceType device = DeviceType.of(context.request().getHeader("User-Agent"));
        try (KeyBytes sessionSecret = KeyBytes.random()) {
            byte[] lookupId = SUITE.sessionLookupId(sessionSecret);
            AtomicBoolean mayHaveRow = new AtomicBoolean();
            Runnable write =
                    () -> {
                        // Before the commit, because a commit can work and still give an error.
                        mayHaveRow.set(true);
                        sql.asUser(tx -> {
                            alsoWrite.accept(tx);
                            if (accounts.isClosing(tx) && login == null) {
                                throw new Refusal(ErrorCode.ACCOUNT_CLOSING);
                            }
                            old.ifPresent(name -> lock.end(tx, name, LockReason.USER_LOCK));
                            return add(tx, vault, login, device, sessionSecret, keys.current());
                        });
                    };
            try {
                vaults.open(vault, login.sub(), keys, write);
            } catch (RuntimeException | Error failure) {
                if (mayHaveRow.get()) {
                    deleteAfter(failure, new SessionName(lookupId, login.sid()), vault.id());
                }
                throw failure;
            }
            VaultCookie.set(context, sessionSecret);
        }
    }

    private VaultSessionId add(
            Tx tx,
            VaultRef vault,
            Login login,
            DeviceType device,
            KeyBytes sessionSecret,
            KeyBytes vaultKey) {
        Instant totalEnd =
                sessions.totalEnd(tx, limits.total(), login.at().plus(limits.loginMax()))
                        .orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
        VaultSessionId id = new VaultSessionId(UUID.randomUUID());
        LockContext.Session bound =
                new LockContext.Session(
                        vault.id().value(),
                        id.value(),
                        login.sub(),
                        login.sid(),
                        vault.epoch(),
                        totalEnd);
        NewSession session =
                new NewSession(
                        id,
                        SUITE.sessionLookupId(sessionSecret),
                        login.sid(),
                        device,
                        SessionKeys.lock(sessionSecret, vaultKey, bound),
                        totalEnd);
        sessions.add(tx, vault, session, limits.idle());
        tx.changed(ChangeKind.VAULT_SESSION, id.value());
        log.add(
                tx,
                new AccessEvent(
                        AccessAction.VAULT_UNLOCKED,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(id.value())));
        return id;
    }

    /**
     * The log has "unlocked" for this session, so it also gets "locked". Without the database the
     * row stays until SessionSweep does the same. Nobody has its cookie.
     */
    private void deleteAfter(Throwable failure, SessionName session, VaultId vault) {
        try {
            lock.endFailed(session, vault);
        } catch (RuntimeException e) {
            failure.addSuppressed(e);
        }
    }
}
