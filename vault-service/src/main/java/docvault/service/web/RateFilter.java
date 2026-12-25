package docvault.service.web;

import docvault.service.account.Login;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.vertx.http.runtime.security.QuarkusHttpUser;
import io.quarkus.vertx.http.runtime.security.SecurityHandlerPriorities;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Step 4 of the checks: the request rate of a user (docs/spec/03, section 2). Only the checked
 * login says who it is. Requests without a login have their limit in "web".
 */
@Singleton
class RateFilter {

    /** Directly after CsrfFilter, so a page of another site cannot use up the requests. */
    private static final int ORDER = 2 - SecurityHandlerPriorities.AUTHORIZATION;

    private final UserRates rates;

    @Inject
    RateFilter(WebLimits limits, SteadyClock clock) {
        this.rates = new UserRates(limits.maxRate(), clock::nanoTime);
    }

    void addFilter(@Observes Router router) {
        router.route().order(ORDER).handler(this::filter);
    }

    /**
     * The public configuration never reads the login. Else it would need Keycloak when a login must
     * be renewed.
     */
    private void filter(RoutingContext context) {
        if (Route.of(context.request().path()) == Route.PUBLIC_CONFIG) {
            context.next();
            return;
        }
        // It would answer a broken cookie with 401, but an open path takes it as no login.
        context.remove(QuarkusHttpUser.AUTH_FAILURE_HANDLER);
        QuarkusHttpUser.getSecurityIdentity(context, null)
                .subscribe()
                .with(identity -> count(context, identity), failure -> context.next());
    }

    private void count(RoutingContext context, SecurityIdentity identity) {
        if (Login.of(identity).map(login -> rates.take(login.sub())).orElse(true)) {
            context.next();
        } else {
            ErrorMapper.answer(context, new Refusal(ErrorCode.TOO_MANY_REQUESTS));
        }
    }
}
