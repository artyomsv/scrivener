package docvault.service.account;

import io.vertx.core.http.Cookie;
import io.vertx.ext.web.RoutingContext;
import java.util.List;

/** The login cookies of Quarkus. It deletes them itself, but only when it knows Keycloak. */
final class LoginCookies {

    /** A long login has more than one cookie, and their names start with the same word. */
    private static final String NAME = "q_session";

    /** The value "cookie-path" in application.yml. Else the browser keeps the cookie. */
    private static final String PATH = "/api";

    private LoginCookies() {}

    static void delete(RoutingContext context) {
        for (Cookie known : List.copyOf(context.request().cookies())) {
            if (known.getName().startsWith(NAME)) {
                Cookie ended = Cookie.cookie(known.getName(), "");
                ended.setHttpOnly(true);
                ended.setSecure(true);
                ended.setPath(PATH);
                ended.setMaxAge(0);
                context.response().addCookie(ended);
            }
        }
    }
}
