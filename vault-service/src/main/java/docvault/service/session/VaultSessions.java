package docvault.service.session;

import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.Suite1;
import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.accesslog.LockReason;
import docvault.service.account.Login;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.session.dao.VaultSessionDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import docvault.service.web.VaultCookie;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Instant;
import java.util.Arrays;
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

    @Inject
    VaultSessions(
            Sql sql,
            OpenVaults vaults,
            VaultSessionDao sessions,
            SessionLimits limits,
            AccessLog log) {
        this.sql = sql;
        this.vaults = vaults;
        this.sessions = sessions;
        this.limits = limits;
        this.log = log;
    }

    /**
     * Opens the vault for this browser and gives it a new cookie. The old session of the browser
     * ends. After a failure there is no new session and no cookie.
     *
     * <p>The caller has tested the key, is in no transaction, and closes its own key.
     *
     * @param login the login of this request
     * @param vault loaded for the same user
     * @param alsoWrite what belongs to the unlock, for example the used check. It is in the
     *     transaction of the session row. It can run twice, and it does not run when there is no
     *     place for one more vault
     */
    public void start(
            RoutingContext context,
            Login login,
            VaultRef vault,
            KeyBytes vaultKey,
            Consumer<Tx> alsoWrite) {
        Optional<byte[]> oldLookupId = lookupIdOfTheCookie(context);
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
                            oldLookupId.ifPresent(old -> end(tx, old, login));
                            return add(tx, vault, login, device, sessionSecret, vaultKey);
                        });
                    };
            try {
                vaults.open(vault, login.sub(), vaultKey, write);
            } catch (RuntimeException | Error failure) {
                if (mayHaveRow.get()) {
                    deleteAfter(failure, lookupId, login);
                }
                throw failure;
            }
            VaultCookie.set(context, sessionSecret);
        }
    }

    private static Optional<byte[]> lookupIdOfTheCookie(RoutingContext context) {
        return VaultCookie.read(context)
                .map(sessionSecret -> {
                    try (sessionSecret) {
                        return SUITE.sessionLookupId(sessionSecret);
                    }
                });
    }

    private void end(Tx tx, byte[] lookupId, Login login) {
        sessions.delete(tx, lookupId, login.sid())
                .ifPresent(old ->
                        log.add(
                                tx,
                                event(
                                        AccessAction.VAULT_LOCKED,
                                        Optional.of(old.reason()),
                                        old.id())));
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
                        lock(sessionSecret, vaultKey, bound),
                        totalEnd);
        sessions.add(tx, vault, session, limits.idle());
        log.add(tx, event(AccessAction.VAULT_UNLOCKED, Optional.empty(), id));
        return id;
    }

    private static byte[] lock(
            KeyBytes sessionSecret, KeyBytes vaultKey, LockContext.Session bound) {
        byte[] copy = vaultKey.copy();
        try (KeyBytes lockKey = SUITE.sessionLockKey(sessionSecret)) {
            return SUITE.lock(lockKey, copy, bound);
        } finally {
            Arrays.fill(copy, (byte) 0);
        }
    }

    /** Without the database the row stays until its end. Nobody has its cookie. */
    private void deleteAfter(Throwable failure, byte[] lookupId, Login login) {
        try {
            sql.asUser(tx -> sessions.delete(tx, lookupId, login.sid()));
        } catch (RuntimeException e) {
            failure.addSuppressed(e);
        }
    }

    private static AccessEvent event(
            AccessAction action, Optional<LockReason> reason, VaultSessionId session) {
        return new AccessEvent(action, reason, Optional.empty(), Optional.of(session.value()));
    }
}
