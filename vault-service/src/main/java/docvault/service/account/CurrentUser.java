package docvault.service.account;

import docvault.service.db.SignedInUser;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.security.AuthenticationException;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Who sends this request (docs/spec/01, section 12). All of it comes from the login cookie, which
 * Quarkus has decrypted and checked. No header and no parameter can change it.
 */
@RequestScoped
public class CurrentUser implements SignedInUser {

    private final SecurityIdentity identity;

    @Inject
    CurrentUser(SecurityIdentity identity) {
        this.identity = identity;
    }

    /**
     * An open path comes here also with a broken or old cookie. That is no login. But nobody knows
     * it when Keycloak does not answer.
     */
    public Optional<Login> login() {
        try {
            return Login.of(identity);
        } catch (RuntimeException failure) {
            if (LoginRenewal.gotNoAnswer(failure)) {
                throw new Refusal(ErrorCode.LOGIN_SERVICE_UNAVAILABLE);
            }
            if (failure instanceof AuthenticationException) {
                return Optional.empty();
            }
            throw failure;
        }
    }

    @Override
    public String requireSub() {
        return login().map(Login::sub).orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
    }

    /** Only for a request with a login. */
    List<Role> roles() {
        return Arrays.stream(Role.values())
                .filter(role -> identity.hasRole(role.keycloakName()))
                .toList();
    }
}
