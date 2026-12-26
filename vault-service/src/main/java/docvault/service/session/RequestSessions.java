package docvault.service.session;

import docvault.service.account.Login;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.session.dao.VaultSessionDao;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.security.identity.CurrentIdentityAssociation;
import io.quarkus.security.identity.SecurityIdentity;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.control.ActivateRequestContext;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;

/**
 * The vault session of a request (docs/spec/01, section 10.4). A "yes" lets the request go on. It
 * is no key: each use of the vault asks again with {@link OpenVaults#withVault}.
 */
@Singleton
public class RequestSessions {

    /** What a request does with the idle end of its session. */
    public enum IdleEnd {
        /** An action of the person started the request. */
        MOVES,
        STAYS
    }

    private final CurrentIdentityAssociation current;
    private final Sql sql;
    private final SessionCheck check;
    private final VaultSessionDao sessions;
    private final OpenVaults vaults;
    private final SessionLimits limits;
    private final SessionMismatch mismatch;

    @Inject
    RequestSessions(
            CurrentIdentityAssociation current,
            Sql sql,
            SessionCheck check,
            VaultSessionDao sessions,
            OpenVaults vaults,
            SessionLimits limits,
            SessionMismatch mismatch) {
        this.current = current;
        this.sql = sql;
        this.check = check;
        this.sessions = sessions;
        this.vaults = vaults;
        this.limits = limits;
        this.mismatch = mismatch;
    }

    /**
     * True when the vault is open in this browser. A cookie of another login ends the session of
     * the cookie. The caller gets the same "no" for each reason.
     *
     * <p>It runs before Quarkus knows whose request it is, so it says it for the database.
     */
    @ActivateRequestContext
    public boolean permits(RoutingContext context, SecurityIdentity identity, IdleEnd idleEnd) {
        current.setIdentity(identity);
        Login login = Login.of(identity).orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
        Optional<SessionName> name = SessionName.sentBy(context, login);
        if (name.isEmpty()) {
            return false;
        }
        Optional<Boolean> isOpen = sql.asUser(tx -> use(tx, name.get(), idleEnd));
        if (isOpen.isEmpty()) {
            mismatch.end(name.get(), login);
        }
        return isOpen.orElse(false);
    }

    /** Empty when this login has no such session, or when it has ended. */
    private Optional<Boolean> use(Tx tx, SessionName name, IdleEnd idleEnd) {
        return sessions.valid(tx, name.lookupId(), name.sid())
                .map(session -> {
                    boolean isOpen = isInMemory(tx, session);
                    if (isOpen && idleEnd == IdleEnd.MOVES) {
                        sessions.keepOpen(tx, name.lookupId(), name.sid(), limits.idle());
                    }
                    return isOpen;
                });
    }

    /**
     * When the session of this browser ends. Empty when its vault is not open. It only reads, so it
     * is right for a request that the page repeats by itself.
     */
    public Optional<SessionEnds> ends(RoutingContext context, Login login) {
        return SessionName.sentBy(context, login)
                .flatMap(name ->
                        sql.asUser(tx ->
                                sessions.valid(tx, name.lookupId(), name.sid())
                                        .filter(session -> isInMemory(tx, session))
                                        .map(session -> {
                                            sessions.keepOpen(
                                                    tx, name.lookupId(), name.sid(), limits.idle());
                                            return session.ends();
                                        })));
    }

    /** The session of this browser for {@link OpenVaults#withVault}. Empty like {@link #ends}. */
    public Optional<SessionName> openSession(RoutingContext context, Login login) {
        return ends(context, login).flatMap(ends -> SessionName.sentBy(context, login));
    }

    private boolean isInMemory(Tx tx, StoredSession session) {
        return check.vaultOf(tx, session).filter(vaults::isOpen).isPresent();
    }
}
