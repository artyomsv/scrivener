package docvault.service.web;

import io.quarkus.runtime.configuration.MemorySize;
import io.quarkus.vertx.http.runtime.RouteConstants;
import io.vertx.core.http.HttpHeaders;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Locale;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Refuses a body whose announced length is over L20, before a byte of it is read. For a raw body
 * the limit is L11. JsonBody counts the bytes of a body without a length.
 */
@Singleton
class BodyLimit {

    /** Before the limit of Quarkus for all requests, because that one answers without a body. */
    private static final int ORDER = RouteConstants.ROUTE_ORDER_UPLOAD_LIMIT - 1;

    /** The type of a raw body. Its path has an own limit (docs/spec/03, section 1). */
    private static final String RAW = "application/octet-stream";

    private final long limit;
    private final long rawLimit;

    @Inject
    BodyLimit(
            WebLimits limits,
            @ConfigProperty(name = "quarkus.http.limits.max-body-size") MemorySize rawLimit) {
        this.limit = limits.maxJson().asLongValue();
        this.rawLimit = rawLimit.asLongValue();
    }

    void addFilter(@Observes Router router) {
        router.route().order(ORDER).handler(this::check);
    }

    private void check(RoutingContext context) {
        String length = context.request().getHeader(HttpHeaders.CONTENT_LENGTH);
        String type = context.request().getHeader(HttpHeaders.CONTENT_TYPE);
        boolean raw = type != null && type.toLowerCase(Locale.ROOT).startsWith(RAW);
        // Vert.x refuses a length that is no number before this handler.
        if (length != null
                && !context.request().path().equals("/api/uploads")
                && Long.parseLong(length) > (raw ? rawLimit : limit)) {
            ErrorMapper.answer(context, new Refusal(ErrorCode.FILE_TOO_LARGE));
        } else {
            context.next();
        }
    }
}
