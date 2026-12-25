package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.stack.Place.Kind;
import docvault.stack.Report.Fault;
import docvault.stack.Report.Hit;
import docvault.stack.Report.Reason;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The search in the containers of a running stack: logs, own files, volumes and settings. A helper
 * container holds the control markers. This test stops the stack.
 */
@Tag("search")
@Covers("NFR-62")
class StackSearchTest {

    private static final String PROJECT = System.getProperty("docvault.stack.project");

    /** A client of the realm. Its name is no secret, and Keycloak keeps it in the database. */
    private static final Marker KNOWN = new Marker("known", "docvault-accounts");

    private static final Map<Kind, Marker> CONTROLS = oneForEachKind("control");

    private static final Map<Kind, Marker> LEAKS = oneForEachKind("leak");

    private static final List<String> HELPERS = new ArrayList<>();

    private static List<String> stack = List.of();

    private static String control;

    private static String leak;

    @BeforeAll
    static void startTheHelpers() throws IOException {
        stack = Docker.containers(PROJECT);
        String image = Docker.imageOf(oneOf("postgres"));
        control = helper(image, CONTROLS);
        leak = helper(image, LEAKS);
    }

    @AfterAll
    static void removeTheHelpers() throws IOException {
        for (String helper : HELPERS) {
            Docker.remove(helper);
        }
    }

    /** Also a marker that was written to the log in Base64, and one in a gzip file of a volume. */
    @Test
    void aMarkerInEachKindOfPlaceIsFound() throws Exception {
        String name = Docker.nameOf(leak);

        Report report = search(List.of(control, leak), LEAKS.values());

        assertEquals(Set.of(), report.faults());
        for (Hit expected :
                List.of(
                        hit(Kind.LOG, name, "Base64 2"),
                        hit(Kind.VOLUME, name + ":/test-volume", "plain"),
                        hit(Kind.LAYER, name + ":/TEST-control", "plain"),
                        hit(Kind.SETTINGS, name, "plain"))) {
            assertTrue(report.hits().contains(expected), expected + " is not in " + report.hits());
        }
    }

    @Test
    void withoutTheHelperTheSearchIsRed() throws Exception {
        Report report = search(List.of(leak), Set.of(Marker.fresh("missing")));

        assertEquals(
                Set.of(Kind.values()),
                report.faults().stream()
                        .filter(fault -> fault.reason() == Reason.NO_CONTROL)
                        .map(Fault::kind)
                        .collect(Collectors.toSet()));
    }

    @Test
    void aContainerThatIsAwayIsAFault() {
        Place away = new Place(Kind.LOG, "TEST-away", () -> Docker.log("TEST-away"));

        Report report = new MarkerSearch(Map.of()).search(List.of(away), LEAKS.values());

        assertTrue(
                report.faults().contains(new Fault(Kind.LOG, "TEST-away", Reason.UNREADABLE)),
                report.toString());
    }

    @Test
    void theStackKeepsNothingThatAStrangerSends() throws Exception {
        List<Marker> sent = sendMarkers();
        Docker.stop(stack);
        List<String> containers = new ArrayList<>(stack);
        containers.add(control);

        List<Marker> searched = new ArrayList<>(sent);
        searched.add(KNOWN);
        Report report = search(containers, searched);

        // The search looks at the real data and not only at the helper.
        String database = Docker.nameOf(oneOf("postgres")) + ":/var/lib/postgresql";
        assertTrue(
                report.hits()
                        .contains(
                                new Hit(
                                        Kind.VOLUME,
                                        database,
                                        KNOWN.name(),
                                        "UTF-8, plain, as written, NFC")),
                "the database has no known text: " + report.hits());
        assertEquals(
                Set.of(),
                report.hits().stream()
                        .filter(hit -> !hit.marker().equals(KNOWN.name()))
                        .collect(Collectors.toSet()));
        assertEquals(Set.of(), report.faults());
    }

    /** Each request has its markers in another part. */
    private static List<Marker> sendMarkers()
            throws IOException, InterruptedException, GeneralSecurityException {
        Marker path = Marker.fresh("path");
        Marker query = Marker.fresh("query");
        Marker header = Marker.fresh("header");
        Marker cookie = Marker.fresh("cookie");
        Marker body = Marker.fresh("body");
        Marker code = Marker.fresh("code");
        Marker person = Marker.fresh("person");
        Marker password = Marker.fresh("password");
        try (HttpClient client = Stack.client()) {
            send(client, to("/" + path.text() + "?a=" + query.text()));
            send(client, to("/api/" + path.text() + "?a=" + query.text()));
            send(
                    client,
                    to("/api/me")
                            .header("X-Canary", header.text())
                            .header("User-Agent", header.text())
                            .header("Cookie", "q_session=" + cookie.text()));
            send(
                    client,
                    to("/api/public-config")
                            .header("X-Docvault-Request", "1")
                            .header("Origin", Stack.APP)
                            .header("Content-Type", "application/json")
                            .POST(BodyPublishers.ofString("{\"" + body.text() + "\": TEST")));
            send(client, to("/api/auth/callback?state=" + code.text() + "&code=" + code.text()));
            String login =
                    "client_id=admin-cli&grant_type=password&username="
                            + URLEncoder.encode(person.text(), UTF_8)
                            + "&password="
                            + URLEncoder.encode(password.text(), UTF_8);
            send(
                    client,
                    request(Stack.REALM + "/protocol/openid-connect/token")
                            .header("Content-Type", "application/x-www-form-urlencoded")
                            .POST(BodyPublishers.ofString(login)));
        }
        return List.of(path, query, header, cookie, body, code, person, password);
    }

    private static void send(HttpClient client, HttpRequest.Builder request)
            throws IOException, InterruptedException {
        int status = client.send(request.build(), BodyHandlers.discarding()).statusCode();
        assertTrue(status < 500, "status " + status);
    }

    private static HttpRequest.Builder to(String path) {
        return request(Stack.APP + path);
    }

    private static HttpRequest.Builder request(String address) {
        return HttpRequest.newBuilder(URI.create(address)).timeout(Stack.LIMIT);
    }

    private static Report search(List<String> containers, Collection<Marker> markers)
            throws IOException {
        return new MarkerSearch(CONTROLS).search(Docker.places(containers), markers);
    }

    private static Hit hit(Kind kind, String place, String writing) {
        return new Hit(
                kind, place, LEAKS.get(kind).name(), "UTF-8, " + writing + ", as written, NFC");
    }

    private static Map<Kind, Marker> oneForEachKind(String area) {
        Map<Kind, Marker> markers = new EnumMap<>(Kind.class);
        for (Kind kind : Kind.values()) {
            markers.put(kind, Marker.fresh(area + "-" + kind.name().toLowerCase(Locale.ROOT)));
        }
        return markers;
    }

    private static String helper(String image, Map<Kind, Marker> markers) throws IOException {
        String container = Docker.withMarkers(image, markers);
        HELPERS.add(container);
        return container;
    }

    private static String oneOf(String service) throws IOException {
        for (String container : stack) {
            if (Docker.nameOf(container).equals(PROJECT + "-" + service + "-1")) {
                return container;
            }
        }
        throw new IllegalStateException("The stack " + PROJECT + " has no container " + service);
    }
}
