package docvault.service.web;

import docvault.service.account.AccountStates;
import docvault.service.account.AppState;
import docvault.service.account.Login;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.vertx.http.runtime.security.QuarkusHttpUser;
import io.vertx.core.http.HttpMethod;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Steps 5 to 8 of the checks: role, account, vault and vault session (docs/spec/03, section 2). It
 * runs before the resources, because they look at the body first. In doubt it refuses.
 */
@Singleton
class NeedsFilter {

    /** Step 4, the request rate, has the place between the CSRF rule and this filter. */
    static final int ORDER = CsrfFilter.ORDER + 2;

    /** What still works with a login while the account is being deleted. */
    private static final Set<String> WHILE_CLOSING =
            Set.of("/api/account", "/api/account/deletion", "/api/access-log", "/api/changes");

    private final NeededStates states;
    private final OpenPaths open;
    private final AccountStates accounts;

    @Inject
    NeedsFilter(NeededStates states, OpenPaths open, AccountStates accounts) {
        this.states = states;
        this.open = open;
        this.accounts = accounts;
    }

    void addFilter(@Observes Router router) {
        router.route().order(ORDER).handler(this::filter);
    }

    private void filter(RoutingContext context) {
        String path = context.request().path();
        Map<String, State> methods = states.of(path);
        HttpMethod method = context.request().method();
        // A resource with GET also answers HEAD.
        State needs = methods.get(method.equals(HttpMethod.HEAD) ? "GET" : method.name());
        if (needs == State.A || (methods.isEmpty() && open.holds(path))) {
            context.next();
        } else if (needs == null) {
            refuse(context, methods.isEmpty() ? ErrorCode.NOT_FOUND : ErrorCode.METHOD_NOT_ALLOWED);
        } else {
            QuarkusHttpUser.getSecurityIdentity(context, null)
                    .subscribe()
                    .with(identity -> check(context, needs, identity), context::fail);
        }
    }

    /** LoginCheck has already refused a request without a login. This is the second wall. */
    private void check(RoutingContext context, State needs, SecurityIdentity identity) {
        if (identity == null || Login.of(identity).isEmpty()) {
            refuse(context, ErrorCode.LOGIN_REQUIRED);
        } else if (!needs.role().map(role -> identity.hasRole(role.keycloakName())).orElse(true)) {
            refuse(context, ErrorCode.ROLE_MISSING);
        } else {
            context.vertx()
                    .executeBlocking(() -> accounts.of(identity), false)
                    .onFailure(context::fail)
                    .onSuccess(state -> goOn(context, needs, state));
        }
    }

    private static void goOn(RoutingContext context, State needs, AppState state) {
        faultOf(needs, context.request().path(), state)
                .ifPresentOrElse(code -> refuse(context, code), context::next);
    }

    static Optional<ErrorCode> faultOf(State needs, String path, AppState state) {
        if (state == AppState.CLOSING && !WHILE_CLOSING.contains(path)) {
            return Optional.of(ErrorCode.ACCOUNT_CLOSING);
        }
        if (needs == State.S && state == AppState.NO_VAULT) {
            return Optional.of(ErrorCode.NOT_FOUND);
        }
        return needs == State.V ? vaultSessionFault() : Optional.empty();
    }

    /**
     * Step 8, the one place for the check of the vault session. No vault session exists yet, so
     * each vault is locked.
     */
    private static Optional<ErrorCode> vaultSessionFault() {
        return Optional.of(ErrorCode.VAULT_LOCKED);
    }

    private static void refuse(RoutingContext context, ErrorCode code) {
        ErrorMapper.answer(context, new Refusal(code));
    }
}
