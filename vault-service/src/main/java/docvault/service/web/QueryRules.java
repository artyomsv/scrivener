package docvault.service.web;

import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import io.vertx.core.http.HttpServerRequest;
import jakarta.inject.Inject;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.ext.Provider;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Refuses an unknown or double query parameter (docs/spec/03, section 1). All permitted values are
 * numbers, IDs and fixed words, so an encoded character is refused too, and also a parameter
 * without a value.
 */
@Provider
public class QueryRules implements ContainerRequestFilter {

    private static final Set<String> NAMES =
            Set.of("offset", "limit", "after", "active", "confirm", "version", "last", "documents");
    private static final Pattern PARAMETER = Pattern.compile("([a-z]+)=[A-Za-z0-9._~-]+");

    private final CurrentVertxRequest request;

    @Inject
    QueryRules(CurrentVertxRequest request) {
        this.request = request;
    }

    /** Reads the query as it came. */
    @Override
    public void filter(ContainerRequestContext context) {
        HttpServerRequest current = request.getCurrent().request();
        String query = current.query();
        if (LoginPaths.hasOwnQuery(Route.of(current.path()))) {
            return;
        }
        if (query != null && !query.isEmpty() && !isPermitted(query)) {
            throw new Refusal(ErrorCode.MALFORMED_REQUEST);
        }
    }

    static boolean isPermitted(String query) {
        Set<String> seen = new HashSet<>();
        for (String part : query.split("&", -1)) {
            Matcher parameter = PARAMETER.matcher(part);
            if (!parameter.matches()
                    || !NAMES.contains(parameter.group(1))
                    || !seen.add(parameter.group(1))) {
                return false;
            }
        }
        return true;
    }
}
