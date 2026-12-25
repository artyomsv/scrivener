package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import io.vertx.core.MultiMap;
import io.vertx.core.http.HttpMethod;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The table of part 01, section 13. ChangingRequestTest asks the running service. */
@Covers("NFR-17")
class CsrfFilterTest {

    private static final String APP = "https://app.localhost:8443";
    private static final String PATH = "/api/public-config";
    private static final List<HttpMethod> CHANGING =
            List.of(HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE);

    /** An empty cell is a missing header, and '' is a header without a value. */
    @ParameterizedTest
    @CsvSource({
        "true, 1, https://app.localhost:8443, ",
        "true, 1, https://app.localhost:8443, same-origin",
        "true, 1, , same-origin",
        // Step 1
        "false, , https://app.localhost:8443, same-origin",
        "false, '', https://app.localhost:8443, same-origin",
        "false, 0, https://app.localhost:8443, same-origin",
        "false, 11, https://app.localhost:8443, same-origin",
        "false, true, https://app.localhost:8443, same-origin",
        // Step 2. A right Sec-Fetch-Site does not help a wrong Origin.
        "false, 1, null, same-origin",
        "false, 1, '', same-origin",
        "false, 1, https://canary.localhost, same-origin",
        "false, 1, https://canary.localhost, cross-site",
        "false, 1, http://app.localhost:8443, same-origin",
        "false, 1, https://app.localhost, same-origin",
        "false, 1, https://app.localhost:84430, same-origin",
        "false, 1, https://app.localhost:8443/, same-origin",
        "false, 1, https://APP.localhost:8443, same-origin",
        "false, 1, https://canary.app.localhost:8443, same-origin",
        // Step 3
        "false, 1, , ",
        "false, 1, , ''",
        "false, 1, , cross-site",
        "false, 1, , same-site",
        "false, 1, , none",
        "false, 1, , Same-Origin"
    })
    void eachCaseOfTheTable(boolean permitted, String mark, String origin, String site) {
        MultiMap headers = headers(mark, origin, site);

        for (HttpMethod method : CHANGING) {
            assertEquals(permitted, CsrfFilter.isPermitted(method, PATH, headers, APP));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"X-Docvault-Request", "Origin", "Sec-Fetch-Site"})
    void aHeaderThatComesTwiceIsRefused(String name) {
        MultiMap headers = headers("1", name.equals("Origin") ? APP : null, "same-origin");
        assertTrue(CsrfFilter.isPermitted(HttpMethod.POST, PATH, headers, APP));

        headers.add(name, headers.get(name));

        assertFalse(CsrfFilter.isPermitted(HttpMethod.POST, PATH, headers, APP));
    }

    @Test
    void readingNeedsNoHeader() {
        for (HttpMethod method : List.of(HttpMethod.GET, HttpMethod.HEAD)) {
            assertTrue(CsrfFilter.isPermitted(method, PATH, headers(null, null, null), APP));
        }
    }

    /** A new path is in this list, so it is covered too. */
    @Test
    void onlyThePathForKeycloakIsFree() {
        MultiMap none = headers(null, null, null);

        for (Route route : Route.values()) {
            boolean free = route.toString().equals("/api/auth/backchannel-logout");
            for (HttpMethod method : CHANGING) {
                assertEquals(
                        free,
                        CsrfFilter.isPermitted(method, route.toString(), none, APP),
                        route::toString);
            }
        }
        String path = "/api/auth/backchannel-logout";
        assertTrue(CsrfFilter.isPermitted(HttpMethod.POST, path, none, APP));
        assertFalse(CsrfFilter.isPermitted(HttpMethod.POST, path + "/", none, APP));
        assertFalse(CsrfFilter.isPermitted(HttpMethod.POST, path + "/TEST-", none, APP));
    }

    private static MultiMap headers(String mark, String origin, String site) {
        MultiMap headers = MultiMap.caseInsensitiveMultiMap();
        if (mark != null) {
            headers.add("X-Docvault-Request", mark);
        }
        if (origin != null) {
            headers.add("Origin", origin);
        }
        if (site != null) {
            headers.add("Sec-Fetch-Site", site);
        }
        return headers;
    }
}
