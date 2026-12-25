package docvault.service.web;

import io.quarkus.test.Mock;
import io.vertx.ext.web.Router;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;

/** Opens the paths of TestResource, and adds one path that no resource answers. */
@Mock
@Singleton
class TestPaths extends OpenPaths {

    static final String START = "/api/test/";
    static final String FAILS_IN_THE_ROUTER = START + "router";

    @Override
    boolean holds(String path) {
        return path.startsWith(START) || super.holds(path);
    }

    void addRoute(@Observes Router router) {
        router.route(FAILS_IN_THE_ROUTER)
                .handler(context -> {
                    throw new IllegalStateException("CANARY-message");
                });
    }
}
