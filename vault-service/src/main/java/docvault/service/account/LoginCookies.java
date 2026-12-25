package docvault.service.account;

import io.vertx.core.http.Cookie;
import io.vertx.ext.web.RoutingContext;

/** The login cookies of Quarkus. It deletes them itself, but only when it knows Keycloak. */
final class LoginCookies {

    /** A long login has more than one cookie, and their names start with the same word. */
    private static final String NAME = "q_session";

    /** The value "cookie-path" in application.yml. Else the browser keeps the cookie. */
    private static final String PATH = "/api";

    private LoginCookies() {}

    static void delete(RoutingContext context) {
        context.request().cookies().stream()
                .map(Cookie::getName)
                .filter(name -> name.startsWith(NAME))
                .toList()
                .forEach(name ->
                        context.response()
                                .addCookie(
                                        Cookie.cookie(name, "")
                                                .setPath(PATH)
                                                .setMaxAge(0)
                                                .setSecure(true)
                                                .setHttpOnly(true)));
    }
}
