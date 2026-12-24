package docvault.service.ops;

import io.quarkus.vertx.http.ManagementInterface;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import java.util.Set;

/**
 * The paths of port 9000. Quarkus and its extensions add more paths there, for example a list of
 * all health groups. Each path that is not in this list answers 404.
 */
@Singleton
class ManagementPaths {

    private static final Set<String> PERMITTED =
            Set.of("/q/health/started", "/q/health/ready", "/q/health/live");

    void addFilter(@Observes ManagementInterface management) {
        management.router().route().order(Integer.MIN_VALUE).handler(ManagementPaths::filter);
    }

    private static void filter(RoutingContext context) {
        if (context.normalizedPath().startsWith("/") || PERMITTED.isEmpty()) {
            context.next();
        } else {
            context.response().setStatusCode(404).end();
        }
    }
}
