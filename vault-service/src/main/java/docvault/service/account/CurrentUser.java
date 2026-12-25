package docvault.service.account;

import docvault.service.db.SignedInUser;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.security.AuthenticationCompletionException;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.AuthenticationRedirectException;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Who sends this request (docs/spec/01, section 12). All of it comes from the login cookie, which
 * Quarkus has decrypted and checked. No header and no parameter can change it.
 */
@RequestScoped
public class CurrentUser implements SignedInUser {

    /** The roles of people. Keycloak has others, for example the one of the runner. */
    private static final Set<String> ROLES = Set.of("corpus-editor", "operator");

    private final SecurityIdentity identity;

    @Inject
    CurrentUser(SecurityIdentity identity) {
        this.identity = identity;
    }

    /** An open path comes here also with a broken or old cookie. That is no login. */
    public Optional<Login> login() {
        try {
            return Login.of(identity);
        } catch (AuthenticationFailedException
                | AuthenticationCompletionException
                | AuthenticationRedirectException _) {
            return Optional.empty();
        }
    }

    @Override
    public String requireSub() {
        return login().map(Login::sub).orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
    }

    /** Only for a request with a login. */
    List<String> roles() {
        return identity.getRoles().stream().filter(ROLES::contains).sorted().toList();
    }
}
