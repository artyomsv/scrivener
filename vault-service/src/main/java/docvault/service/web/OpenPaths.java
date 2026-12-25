package docvault.service.web;

import jakarta.inject.Singleton;
import java.util.Set;

/** The list for PublicPaths. A bean, so that the tests can add their own paths. */
@Singleton
class OpenPaths {

    private static final Set<String> WITHOUT_LOGIN = Set.of("/api/public-config");

    /** The path as it came, so another spelling of a path is not in the list. */
    boolean holds(String path) {
        return WITHOUT_LOGIN.contains(path);
    }
}
