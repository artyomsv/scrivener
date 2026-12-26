package docvault.service.web;

import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;

/**
 * Our rules for the three login paths (docs/spec/01, section 12.1). They run before the login check
 * of Quarkus, because that check ends the login on the logout path and sends the browser away.
 */
@Singleton
class LoginPaths {

    void addFilter(@Observes Router router) {
        router.route().order(Integer.MIN_VALUE).handler(LoginPaths::filter);
    }

    private static void filter(RoutingContext context) {
        Route route = Route.of(context.request().path());
        boolean permitted =
                switch (route) {
                    case AUTH_LOGIN ->
                            isGet(context)
                                    && hasQuery(context, "prompt=login")
                                    && (!hasAnyQuery(context) || isNotFromAnotherSite(context));
                    case AUTH_CALLBACK -> isGet(context);
                    case AUTH_LOGOUT ->
                            isGet(context)
                                    && hasQuery(context, "")
                                    && isNotFromAnotherSite(context);
                    default -> true;
                };
        if (!permitted) {
            return;
        }
        if (route == Route.AUTH_LOGOUT) {
            // Here, so that each logout does it, also one without a login or without Keycloak.
            VaultCookie.delete(context);
        }
        if (route == Route.AUTH_CALLBACK || route == Route.AUTH_LOGOUT) {
            context.addHeadersEndHandler(result -> leadToTheStartPage(context.response()));
        }
        context.next();
    }

    /** A person opens these three paths as a page. A script says that it is one. */
    static boolean isPage(RoutingContext context) {
        return switch (Route.of(context.request().path())) {
            case AUTH_LOGIN, AUTH_CALLBACK, AUTH_LOGOUT -> !LoginCheck.isScript(context);
            default -> false;
        };
    }

    /**
     * Without Keycloak nobody can log in, and a page must not show JSON. The welcome page gets the
     * reason from /api/me. The target is a fixed text, and it does not lead back here by itself.
     */
    static void leadToTheWelcomePage(HttpServerResponse response) {
        response.setStatusCode(302).putHeader(HttpHeaders.LOCATION, "/welcome").end();
    }

    /** The queries of these paths are not those of QueryRules. */
    static boolean hasOwnQuery(Route route) {
        return route == Route.AUTH_LOGIN || route == Route.AUTH_CALLBACK;
    }

    private static boolean isGet(RoutingContext context) {
        return context.request().method().equals(HttpMethod.GET)
                || refuse(context, ErrorCode.METHOD_NOT_ALLOWED);
    }

    /** Quarkus would give each value of "prompt" to Keycloak. */
    private static boolean hasQuery(RoutingContext context, String permitted) {
        return !hasAnyQuery(context)
                || context.request().query().startsWith(permitted)
                || refuse(context, ErrorCode.MALFORMED_REQUEST);
    }

    private static boolean hasAnyQuery(RoutingContext context) {
        String query = context.request().query();
        return query != null && !query.isEmpty();
    }

    /** Else each web page could log a person out. A fresh login ends the old one too. */
    private static boolean isNotFromAnotherSite(RoutingContext context) {
        return !"cross-site".equals(context.request().getHeader("Sec-Fetch-Site"))
                || refuse(context, ErrorCode.ORIGIN_REFUSED);
    }

    private static boolean refuse(RoutingContext context, ErrorCode code) {
        ErrorMapper.answer(context, new Refusal(code));
        return false;
    }

    /**
     * A person opens these two paths as a page. An old callback, or a logout without a login, must
     * not end on an empty page with the status 401.
     */
    private static void leadToTheStartPage(HttpServerResponse response) {
        if (response.getStatusCode() == ErrorCode.LOGIN_REQUIRED.status()) {
            response.setStatusCode(302).putHeader(HttpHeaders.LOCATION, "/");
            response.headers().remove("WWW-Authenticate");
        }
    }
}
