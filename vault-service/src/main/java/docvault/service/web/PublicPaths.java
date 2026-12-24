package docvault.service.web;

import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import java.util.Set;

/**
 * The paths of the public port that need no login. There is no login yet, so each other path
 * answers 404, also a path that an extension adds.
 */
@Singleton
class PublicPaths {

    private static final Set<String> WITHOUT_LOGIN = Set.of("/api/public-config");

    void addFilter(@Observes Router router) {
        router.route().order(Integer.MIN_VALUE).handler(PublicPaths::filter);
    }

    private static void filter(RoutingContext context) {
        if (WITHOUT_LOGIN.contains(context.normalizedPath())) {
            context.next();
        } else {
            context.response().setStatusCode(404).end();
        }
    }
}
