package docvault.service.web;

import docvault.service.account.AccountStates;
import docvault.service.account.AppState;
import docvault.service.account.Login;
import docvault.service.session.RequestSessions;
import docvault.service.session.RequestSessions.IdleEnd;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.vertx.http.runtime.security.QuarkusHttpUser;
import io.vertx.core.MultiMap;
import io.vertx.core.http.HttpMethod;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Steps 5 to 9 of the checks: role, account, vault, vault session and set-up (docs/spec/03, section
 * 2). It runs before the resources, because they look at the body and at the IDs first. In doubt it
 * refuses.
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
    private final RequestSessions sessions;

    @Inject
    NeedsFilter(
            NeededStates states, OpenPaths open, AccountStates accounts, RequestSessions sessions) {
        this.states = states;
        this.open = open;
        this.accounts = accounts;
        this.sessions = sessions;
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
                    .executeBlocking(() -> faultOf(context, needs, identity), false)
                    .onFailure(context::fail)
                    .onSuccess(fault ->
                            fault.ifPresentOrElse(code -> refuse(context, code), context::next));
        }
    }

    private Optional<ErrorCode> faultOf(
            RoutingContext context, State needs, SecurityIdentity identity) {
        AppState state = accounts.of(identity);
        Optional<ErrorCode> fault = faultOf(needs, context.request().path(), state);
        return fault.isEmpty() && needs == State.V ? sessionFault(context, identity, state) : fault;
    }

    /** Steps 8 and 9. Nobody has looked at an ID of the request, so no answer depends on one. */
    private Optional<ErrorCode> sessionFault(
            RoutingContext context, SecurityIdentity identity, AppState state) {
        Optional<ErrorCode> setupFault = setupFault(context.request().path(), state);
        IdleEnd idleEnd =
                setupFault.isEmpty()
                                && (context.request().path().equals("/api/vault/activity")
                                        || isActionOfTheUser(context.request().headers()))
                        ? IdleEnd.MOVES
                        : IdleEnd.STAYS;
        return sessions.permits(context, identity, idleEnd)
                ? setupFault
                : Optional.of(ErrorCode.VAULT_LOCKED);
    }

    /** Another site cannot send this header. With a second value it does not count. */
    static boolean isActionOfTheUser(MultiMap headers) {
        return List.of("user").equals(headers.getAll("X-Docvault-Activity"));
    }

    /**
     * During the first run only the paths of the vault itself work: its methods, checks, sessions
     * and the lock. All other paths with the state V are of docs/spec/03, sections 10 to 14.
     */
    static Optional<ErrorCode> setupFault(String path, AppState state) {
        boolean isOfTheVault = path.equals("/api/vault") || path.startsWith("/api/vault/");
        return state == AppState.SETUP && !isOfTheVault
                ? Optional.of(ErrorCode.VAULT_SETUP_INCOMPLETE)
                : Optional.empty();
    }

    /** Steps 6 and 7. */
    static Optional<ErrorCode> faultOf(State needs, String path, AppState state) {
        if (state == AppState.CLOSING && !WHILE_CLOSING.contains(path)) {
            return Optional.of(ErrorCode.ACCOUNT_CLOSING);
        }
        if (needs == State.S && state == AppState.NO_VAULT) {
            return Optional.of(ErrorCode.NOT_FOUND);
        }
        return Optional.empty();
    }

    private static void refuse(RoutingContext context, ErrorCode code) {
        ErrorMapper.answer(context, new Refusal(code));
    }
}
