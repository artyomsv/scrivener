package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.stack.Place.Kind;
import docvault.stack.Report.Hit;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Looks into the running containers. Each folder in memory and the open files get an own marker
 * first, and a search that does not find it there is red.
 */
final class LiveSearch {

    /** What a search found, and the hits that it must have. */
    record Result(Report report, Set<Hit> planted) {}

    private final Containers stack;

    /** The helper that holds a marker for each kind of place. */
    private final String control;

    private final Map<Kind, Marker> controls;

    LiveSearch(Containers stack, String control, Map<Kind, Marker> controls) {
        this.stack = stack;
        this.control = control;
        this.controls = controls;
    }

    /**
     * Folders in memory. The keys and the files go through the first two. Not here: the folders of
     * Keycloak and of the storage, and /dev/shm of the database.
     */
    private Map<String, List<String>> memory() {
        return Map.of(
                stack.service(), List.of("/tmp", "/dev/shm"),
                stack.web(), List.of("/tmp", "/dev/shm"),
                stack.postgres(), List.of("/tmp", "/run/postgresql"));
    }

    /**
     * No secret is in web and vault-service: their logs, settings, volumes, own files, folders in
     * memory and open files, also deleted ones; and in the folders in memory of the database.
     */
    void assertNothingIn(String moment, List<Marker> secrets) throws IOException {
        Result result = search(moment, secrets);

        assertEquals(new Report(result.planted(), Set.of()), result.report(), moment);
    }

    Result search(String moment, List<Marker> secrets) throws IOException {
        Instant start = Instant.now();
        Marker planted = Marker.fresh("memory");
        Set<Hit> expected = new HashSet<>();
        List<Place> places =
                new ArrayList<>(Docker.places(List.of(control, stack.web(), stack.service())));
        for (Map.Entry<String, List<String>> memory : memory().entrySet()) {
            for (String folder : memory.getValue()) {
                Docker.writeToMemory(memory.getKey(), folder, planted);
                places.add(Docker.memoryOf(memory.getKey(), folder));
                expected.add(plain(places.getLast(), planted));
            }
        }
        for (String container : List.of(stack.web(), stack.service())) {
            places.add(OpenFiles.of(container, planted));
            expected.add(plain(places.getLast(), planted));
        }
        List<Marker> searched = new ArrayList<>(secrets);
        searched.add(planted);

        Report report = new MarkerSearch(controls).search(places, searched);

        long millis = Duration.between(start, Instant.now()).toMillis();
        Measured.note("search " + moment + ": " + places.size() + " places, " + millis + " ms");
        return new Result(report, expected);
    }

    private static Hit plain(Place place, Marker marker) {
        return new Hit(place.kind(), place.name(), marker.name(), "UTF-8, plain, as written, NFC");
    }
}
