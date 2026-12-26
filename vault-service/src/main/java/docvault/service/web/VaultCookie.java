package docvault.service.web;

import docvault.crypto.KeyBytes;
import io.vertx.core.http.Cookie;
import io.vertx.core.http.CookieSameSite;
import io.vertx.ext.web.RoutingContext;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.regex.Pattern;

/**
 * The cookie of the vault session (docs/spec/01, section 10.1). It is the only place of the session
 * secret. The cookie text itself stays in the heap for a while, and nobody can overwrite it.
 */
public final class VaultCookie {

    private static final String NAME = "__Host-docvault";

    /** 32 bytes as base64url without padding. */
    private static final Pattern VALUE = Pattern.compile("[A-Za-z0-9_-]{43}");

    private VaultCookie() {}

    /** The browser keeps it until its own end. The caller closes the secret. */
    public static void set(RoutingContext context, KeyBytes sessionSecret) {
        byte[] bytes = sessionSecret.copy();
        byte[] encoded = Base64.getUrlEncoder().withoutPadding().encode(bytes);
        try {
            add(context, new String(encoded, StandardCharsets.US_ASCII), OptionalLong.empty());
        } finally {
            Arrays.fill(bytes, (byte) 0);
            Arrays.fill(encoded, (byte) 0);
        }
    }

    /**
     * The secret that the browser sent. Empty without a cookie of our form. The caller closes it.
     */
    public static Optional<KeyBytes> read(RoutingContext context) {
        Cookie sent = context.request().getCookie(NAME);
        return sent == null ? Optional.empty() : read(sent.getValue());
    }

    static Optional<KeyBytes> read(String value) {
        if (!VALUE.matcher(value).matches()) {
            return Optional.empty();
        }
        byte[] encoded = value.getBytes(StandardCharsets.US_ASCII);
        byte[] bytes = Base64.getUrlDecoder().decode(encoded);
        try {
            return Optional.of(KeyBytes.copyOf(bytes));
        } finally {
            Arrays.fill(bytes, (byte) 0);
            Arrays.fill(encoded, (byte) 0);
        }
    }

    /** Also when the request has none. Without its secret, nobody can open the row again. */
    public static void delete(RoutingContext context) {
        add(context, "", OptionalLong.of(0));
    }

    /** Without an age, the browser drops the cookie at its own end. */
    private static void add(RoutingContext context, String value, OptionalLong maxAge) {
        Cookie cookie = Cookie.cookie(NAME, value);
        cookie.setHttpOnly(true);
        cookie.setSecure(true);
        cookie.setSameSite(CookieSameSite.STRICT);
        cookie.setPath("/");
        maxAge.ifPresent(cookie::setMaxAge);
        context.response().addCookie(cookie);
    }
}
