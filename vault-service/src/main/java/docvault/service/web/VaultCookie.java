package docvault.service.web;

import io.vertx.core.http.Cookie;
import io.vertx.core.http.CookieSameSite;
import io.vertx.ext.web.RoutingContext;

/** The cookie of the vault session (docs/spec/01, section 10.1). Nothing sets it yet. */
final class VaultCookie {

    private static final String NAME = "__Host-docvault";

    private VaultCookie() {}

    /** Also when the request has none. Without its secret, nobody can open the row again. */
    static void delete(RoutingContext context) {
        Cookie ended = Cookie.cookie(NAME, "");
        ended.setHttpOnly(true);
        ended.setSecure(true);
        ended.setSameSite(CookieSameSite.STRICT);
        ended.setPath("/");
        ended.setMaxAge(0);
        context.response().addCookie(ended);
    }
}
