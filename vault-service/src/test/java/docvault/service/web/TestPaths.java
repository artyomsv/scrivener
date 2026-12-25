package docvault.service.web;

import io.quarkus.oidc.OIDCException;
import io.quarkus.security.AuthenticationRedirectException;
import io.quarkus.test.Mock;
import io.vertx.ext.web.Router;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import java.util.concurrent.atomic.AtomicInteger;

/** Opens the paths of TestResource, and adds some paths that no resource answers. */
@Mock
@Singleton
class TestPaths extends OpenPaths {

    static final String START = "/api/test/";
    static final String FAILS_IN_THE_ROUTER = START + "router";

    /** The three faults that Quarkus has when somebody has no login. */
    static final String WITHOUT_KEYCLOAK = START + "without-keycloak";

    static final String TO_KEYCLOAK = START + "to-keycloak";

    static final String SCRIPT = START + "script";

    /** Counts the requests that reach it, with each method. */
    static final String CHANGES = START + "changes";

    /** It needs a login, and no resource has it. */
    static final String CLOSED = "/api/test-closed";

    /** The paths of NeedsProbe. They need a login. */
    static final String NEEDS = "/api/test-needs/";

    /** The paths of IsolationProbe. They need a login. */
    static final String ISOLATION = "/api/test-isolation/";

    private final AtomicInteger changes = new AtomicInteger();

    int changes() {
        return changes.get();
    }

    @Override
    boolean holds(String path) {
        return path.startsWith(START) || super.holds(path);
    }

    @Override
    boolean knows(String path) {
        return path.equals(CLOSED)
                || path.startsWith(NEEDS)
                || path.startsWith(ISOLATION)
                || path.startsWith(START)
                || super.knows(path);
    }

    void addRoute(@Observes Router router) {
        router.route(FAILS_IN_THE_ROUTER)
                .handler(context -> {
                    throw new IllegalStateException("CANARY-message");
                });
        router.route(WITHOUT_KEYCLOAK)
                .handler(context -> context.fail(new OIDCException("CANARY-message")));
        router.route(TO_KEYCLOAK)
                .handler(
                        context -> context.fail(new AuthenticationRedirectException(302, "/TEST")));
        router.route(CHANGES)
                .handler(context -> {
                    changes.incrementAndGet();
                    context.response().setStatusCode(204).end();
                });
        router.route(SCRIPT).handler(context -> context.fail(499));
    }
}
