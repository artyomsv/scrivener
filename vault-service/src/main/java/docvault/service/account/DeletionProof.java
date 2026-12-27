package docvault.service.account;

import docvault.service.db.Tx;
import docvault.service.session.RequestSessions;
import docvault.service.vault.CheckPurpose;
import docvault.service.vault.FreshChecks;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Who may ask for the deletion of the account: a person with a fresh check of the vault code or of
 * the recovery key, or else with a fresh login (docs/spec/01, sections 12.2 and 14). A request that
 * names a check never falls back to the login.
 */
@Singleton
class DeletionProof {

    private final RequestSessions sessions;
    private final FreshChecks checks;
    private final FreshLogins logins;

    @Inject
    DeletionProof(RequestSessions sessions, FreshChecks checks, FreshLogins logins) {
        this.sessions = sessions;
        this.checks = checks;
        this.logins = logins;
    }

    /** After a restart the vault opens again. That needs its own transactions. */
    void prepare(RoutingContext context, Login login) {
        if (FreshChecks.isNamed(context)) {
            sessions.openSession(context, login);
        }
    }

    /**
     * True for a deletion at once. The path has the state L, so nobody else has asked whether the
     * vault is open: the vault can be locked after the check has passed.
     */
    boolean permitsAtOnce(Tx tx, RoutingContext context, Login login) {
        if (!FreshChecks.isNamed(context)) {
            if (login == null) {
                logins.require(login);
            }
            return false;
        }
        if (!sessions.isOpen(tx, context, login)) {
            throw new Refusal(ErrorCode.VAULT_LOCKED);
        }
        try {
            checks.use(tx, CheckPurpose.DELETE_ACCOUNT);
            return true;
        } catch (Refusal refused) {
            logins.require(login);
            return false;
        }
    }
}
