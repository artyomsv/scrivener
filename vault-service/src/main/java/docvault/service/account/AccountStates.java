package docvault.service.account;

import docvault.service.db.Tx;
import io.quarkus.security.identity.CurrentIdentityAssociation;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.control.ActivateRequestContext;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/** What the checks before a resource must know about the account (docs/spec/03, section 2). */
@Singleton
public class AccountStates {

    private final CurrentIdentityAssociation current;
    private final Users users;

    @Inject
    AccountStates(CurrentIdentityAssociation current, Users users) {
        this.current = current;
        this.users = users;
    }

    /**
     * The state of the person with this login. It makes no user row. The checks run before Quarkus
     * knows whose request it is, so this method says it for the database.
     *
     * @throws docvault.service.web.Refusal login_required for an old login of a deleted account
     */
    @ActivateRequestContext
    public AppState of(SecurityIdentity identity) {
        current.setIdentity(identity);
        return users.state();
    }

    /** The same for a resource, where the request already has its login. */
    public AppState ofThisRequest() {
        return users.state();
    }

    /**
     * True when the account is being deleted. A transaction that opens or makes a vault asks this
     * again after it holds the row of the vault: the deletion can come after the first check.
     */
    public boolean isClosing(Tx tx) {
        return users.isClosing(tx);
    }

    /** True when the user of this transaction has a row. Without it, there is no access log. */
    public boolean isKnown(Tx tx) {
        return users.isKnown(tx);
    }
}
