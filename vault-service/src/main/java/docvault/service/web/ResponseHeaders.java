package docvault.service.web;

import io.vertx.ext.web.RoutingContext;
import java.util.Map;
import java.util.UUID;

/** The headers of every answer of both ports, also of an error (docs/spec/03, section 1). */
public final class ResponseHeaders {

    static final String REQUEST_ID = "X-Request-Id";

    static final Map<String, String> FIXED =
            Map.of(
                    "Cache-Control", "no-store",
                    "X-Content-Type-Options", "nosniff",
                    "Referrer-Policy", "no-referrer",
                    "Cross-Origin-Resource-Policy", "same-origin",
                    "Content-Security-Policy",
                            "default-src 'none'; frame-ancestors 'none'; sandbox");

    private static final String KEY = ResponseHeaders.class.getName();

    private ResponseHeaders() {}

    /** The first call for a request makes its ID and sets all headers. */
    public static UUID requestId(RoutingContext context) {
        UUID known = context.get(KEY);
        if (known != null) {
            return known;
        }
        UUID id = UUID.randomUUID();
        context.put(KEY, id);
        context.response().putHeader(REQUEST_ID, id.toString());
        FIXED.forEach((name, value) -> context.response().putHeader(name, value));
        return id;
    }
}
