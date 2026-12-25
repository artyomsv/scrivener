package docvault.service.web;

import io.vertx.core.http.HttpMethod;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * The paths of the public port that need no login. There is no login yet, so each other path
 * answers 404, also a path that an extension adds.
 */
@Singleton
class PublicPaths {

    private final OpenPaths open;

    @Inject
    PublicPaths(OpenPaths open) {
        this.open = open;
    }

    void addFilter(@Observes Router router) {
        router.route().order(Integer.MIN_VALUE).handler(this::filter);
    }

    private void filter(RoutingContext context) {
        String path = context.request().path();
        if (!path.startsWith("/api/")) {
            context.response().setStatusCode(404).end();
        } else if (!open.holds(path)) {
            ErrorMapper.answer(context, new Refusal(ErrorCode.NOT_FOUND));
        } else if (context.request().method().equals(HttpMethod.OPTIONS)) {
            // Quarkus answers 200 to it. No other origin may ask us (docs/spec/03, section 1).
            ErrorMapper.answer(context, new Refusal(ErrorCode.METHOD_NOT_ALLOWED));
        } else {
            context.next();
        }
    }
}
