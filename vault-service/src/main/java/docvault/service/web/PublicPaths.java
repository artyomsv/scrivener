package docvault.service.web;

import io.vertx.core.http.HttpMethod;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * The public port answers only on the paths of our list. Each other path is 404, with and without a
 * login, also a path that an extension adds.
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
        } else if (!open.knows(path) || !isAsTheResourcesSeeIt(context, path)) {
            ErrorMapper.answer(context, new Refusal(ErrorCode.NOT_FOUND));
        } else if (context.request().method().equals(HttpMethod.OPTIONS)) {
            // Quarkus answers 200 to it. No other origin may ask us (docs/spec/03, section 1).
            ErrorMapper.answer(context, new Refusal(ErrorCode.METHOD_NOT_ALLOWED));
        } else {
            context.next();
        }
    }

    /**
     * The resources see the normalized path, and without all that follows a ";" in a part of it. The
     * checks before them must not see another path.
     */
    private static boolean isAsTheResourcesSeeIt(RoutingContext context, String path) {
        return path.equals(context.normalizedPath()) && path.indexOf(';') < 0;
    }
}
