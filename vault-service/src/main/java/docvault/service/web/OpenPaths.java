package docvault.service.web;

import jakarta.inject.Singleton;
import java.util.Set;

/**
 * The lists for PublicPaths and LoginCheck. A bean, so that the tests can add their own paths. Each
 * method takes the path as it came, so another spelling of a path is in no list.
 */
@Singleton
class OpenPaths {

    private static final Set<String> WITHOUT_LOGIN = Set.of("/api/public-config", "/api/me");

    /** A path that needs no login. */
    boolean holds(String path) {
        return WITHOUT_LOGIN.contains(path);
    }

    /** A path that we have, also one that needs a login. */
    boolean knows(String path) {
        return Route.of(path) != Route.NONE;
    }
}
