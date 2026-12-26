package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.stack.Place.Kind;
import docvault.stack.Report.Fault;
import docvault.stack.Report.Hit;
import docvault.stack.Report.Reason;
import java.io.IOException;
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
                Docker.KINDS,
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

    /**
     * The two unlock keys are in the memory of the process and nowhere else. The person also locks
     * the vault and logs out.
     */
    @Test
    void theStackKeepsNoUnlockKeyAndNothingThatAStrangerSends() throws Exception {
        List<Marker> sent = new ArrayList<>(Stranger.sendMarkers());
        List<Marker> keys = Person.useAVault();
        sent.addAll(keys);
        assertNoKeyIsInTheTemporaryFiles(keys);
        assertAKeyIsFoundWhereItIs(keys.getFirst());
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

    private static void assertNoKeyIsInTheTemporaryFiles(List<Marker> keys) throws IOException {
        String service = oneOf("vault-service");
        Marker planted = Marker.fresh("memory");
        Docker.writeToMemory(service, planted);
        List<Place> places = new ArrayList<>(Docker.places(List.of(control)));
        places.add(Docker.memoryOf(service));
        List<Marker> searched = new ArrayList<>(keys);
        searched.add(planted);

        Report report = new MarkerSearch(CONTROLS).search(places, searched);

        assertEquals(
                new Report(
                        Set.of(
                                new Hit(
                                        Kind.LAYER,
                                        Docker.nameOf(service) + ":/tmp",
                                        planted.name(),
                                        "UTF-8, plain, as written, NFC")),
                        Set.of()),
                report);
    }

    private static void assertAKeyIsFoundWhereItIs(Marker key) throws IOException {
        Map<Kind, Marker> keys = new EnumMap<>(Kind.class);
        Docker.KINDS.forEach(kind -> keys.put(kind, key));
        String helper = helper(Docker.imageOf(oneOf("postgres")), keys);

        Report report = search(List.of(helper, control), List.of(key));

        assertEquals(
                Docker.KINDS, report.hits().stream().map(Hit::kind).collect(Collectors.toSet()));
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
        for (Kind kind : Docker.KINDS) {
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
