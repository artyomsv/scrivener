package docvault.service.web;

import io.quarkus.vertx.http.runtime.security.SecurityHandlerPriorities;
import io.vertx.core.MultiMap;
import io.vertx.core.http.HttpMethod;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Refuses a changing request that does not come from our own page (docs/spec/01, section 13). The
 * browser sends the login cookie also when another site starts the request. PublicPaths lets only
 * paths under /api come here.
 */
@Singleton
class CsrfFilter {

    /** Directly after the login check, and before all that looks at the body. */
    private static final int ORDER = 1 - SecurityHandlerPriorities.AUTHORIZATION;

    private static final Set<HttpMethod> CHANGING =
            Set.of(HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE);

    /** Keycloak sends it, with a signed token. */
    private static final String FREE = "/api/auth/backchannel-logout";

    private final String app;

    /** Without a value, StartupChecks ends the start with its own code. */
    @Inject
    CsrfFilter(@ConfigProperty(name = "docvault.public-origin") Optional<String> app) {
        this.app = app.orElse("");
    }

    void addFilter(@Observes Router router) {
        router.route().order(ORDER).handler(this::filter);
    }

    private void filter(RoutingContext context) {
        HttpMethod method = context.request().method();
        if (isPermitted(method, context.request().path(), context.request().headers(), app)) {
            context.next();
        } else {
            ErrorMapper.answer(context, new Refusal(ErrorCode.ORIGIN_REFUSED));
        }
    }

    static boolean isPermitted(HttpMethod method, String path, MultiMap headers, String app) {
        return !CHANGING.contains(method) || path.equals(FREE) || isFromTheApp(headers, app);
    }

    /** Compares all values of a header, so a second one cannot hide behind the first. */
    private static boolean isFromTheApp(MultiMap headers, String app) {
        if (!List.of("1").equals(headers.getAll("X-Docvault-Request"))) {
            return false;
        }
        List<String> origins = headers.getAll("Origin");
        return origins.isEmpty()
                ? List.of("same-origin").equals(headers.getAll("Sec-Fetch-Site"))
                : List.of(app).equals(origins);
    }
}
