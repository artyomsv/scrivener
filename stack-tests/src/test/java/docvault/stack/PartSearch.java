package docvault.stack;

import docvault.stack.Place.Kind;
import docvault.stack.Report.Fault;
import docvault.stack.Report.Hit;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Looks for a part of an export in the four containers that the originals go through: web,
 * vault-service, the storage and the database. Each place of them has an own marker, and a place
 * where the search does not find it proves nothing.
 *
 * <p>Folders in memory are no disk (docs/spec/09, section 7), but the search looks there too: no
 * program on this way needs one. Not searched: /data of the storage and /dev/shm of the database,
 * which are in memory, and the memory of a process.
 */
final class PartSearch {

    /** What the search must find at a place, so that "nothing found" means something there. */
    record Known(Kind kind, String place, String marker) {}

    /**
     * @param leaks where the content or a name of an original is readable
     * @param missed the places that the search did not really read
     */
    record Seen(Set<Hit> leaks, Set<Known> missed, Set<Fault> faults) {

        /** The leaks in the container of a service. */
        Set<Hit> of(String service) {
            return leaks.stream()
                    .filter(hit -> hit.place().startsWith(PROJECT + "-" + service + "-1"))
                    .collect(Collectors.toSet());
        }
    }

    static final String PROJECT = System.getProperty("docvault.stack.project");

    /** The folders in memory that a user of the container can write to. */
    private static final Map<String, List<String>> MEMORY =
            Map.of(
                    "web", List.of("/tmp", "/dev/shm"),
                    "vault-service", List.of("/tmp", "/dev/shm"),
                    "s3", List.of("/tmp", "/dev/shm"),
                    "postgres", List.of("/tmp", "/run/postgresql"));

    static final Set<String> SERVICES = MEMORY.keySet();

    /** Their files are in a volume, which the search reads as a whole. */
    private static final Set<String> WITH_A_VOLUME = Set.of("s3", "postgres");

    /** The log lines of a part. Without them, an empty log would look clean. */
    private static final Marker SERVICE_LINE =
            new Marker("part-line", "\"route\":\"/api/exports/{exportId}/parts/{part}\"");

    private static final Marker WEB_LINE =
            new Marker("web-line", "\"route\":\"api\",\"method\":\"GET\"");

    private final Containers stack;

    /** The helper that holds a marker for each kind of place. */
    private final String control;

    private final Map<Kind, Marker> controls;

    private final Marker planted = Marker.fresh("planted");

    PartSearch(Containers stack, String control, Map<Kind, Marker> controls) {
        this.stack = stack;
        this.control = control;
        this.controls = controls;
    }

    /** While all containers run. It writes the own marker into each place first. */
    Seen now(String moment) throws IOException {
        List<Place> places = new ArrayList<>(Docker.places(List.of(control)));
        Set<Known> known = new HashSet<>();
        for (String service : SERVICES) {
            String container = Containers.one(PROJECT, service);
            Docker.writeToLog(container, planted);
            for (Place place : Docker.places(List.of(container))) {
                if (place.kind() == Kind.VOLUME) {
                    Docker.writeToMemory(container, folderOf(place), planted);
                    places.add(still(container, place));
                } else {
                    places.add(place);
                }
                addTo(known, service, place);
            }
            for (String folder : MEMORY.get(service)) {
                Docker.writeToMemory(container, folder, planted);
                places.add(Docker.memoryOf(container, folder));
                known.add(knownAt(service, places.getLast()));
            }
            places.add(openFiles(service, container));
            known.add(knownAt(service, places.getLast()));
        }
        return search(moment, places, known);
    }

    /** The same after the stop of the whole stack: all logs, own files, volumes and settings. */
    Seen afterTheStop() throws IOException {
        List<String> containers = Docker.containers(PROJECT);
        Docker.stop(containers);
        Set<Known> known = new HashSet<>();
        for (String service : SERVICES) {
            String container = Containers.one(PROJECT, service);
            for (Place place : Docker.places(List.of(container))) {
                addTo(known, service, place);
            }
        }
        known.add(new Known(Kind.LOG, PROJECT + "-vault-service-1", SERVICE_LINE.name()));
        known.add(new Known(Kind.LOG, PROJECT + "-web-1", WEB_LINE.name()));
        List<String> all = new ArrayList<>(containers);
        all.add(control);
        return search("after the stop", Docker.places(all), known);
    }

    /**
     * Only the open files of web, for the planted fault: nginx deletes the name of its file at
     * once.
     */
    Set<Hit> keptByWeb() throws IOException {
        List<Place> places = new ArrayList<>(Docker.places(List.of(control)));
        places.add(OpenFiles.of(stack.web(), planted));
        return search("with a kept part", places, Set.of()).of("web");
    }

    private Seen search(String moment, List<Place> places, Set<Known> known) {
        Instant start = Instant.now();
        List<Marker> searched = new ArrayList<>(ExportedFiles.MARKERS);
        searched.addAll(List.of(planted, SERVICE_LINE, WEB_LINE));
        SERVICES.forEach(service -> searched.add(settingOf(service)));

        Report report = new MarkerSearch(controls).search(places, searched);

        long millis = Duration.between(start, Instant.now()).toMillis();
        Measured.note(
                "export, search " + moment + ": " + places.size() + " places, " + millis + " ms");
        Set<String> secrets =
                ExportedFiles.MARKERS.stream().map(Marker::name).collect(Collectors.toSet());
        Set<Known> missed = new HashSet<>(known);
        report.hits()
                .forEach(hit -> missed.remove(new Known(hit.kind(), hit.place(), hit.marker())));
        return new Seen(
                report.hits().stream()
                        .filter(hit -> secrets.contains(hit.marker()))
                        .collect(Collectors.toSet()),
                missed,
                report.faults());
    }

    /** Nobody can write an own file next to the image. There the helper has the marker. */
    private void addTo(Set<Known> known, String service, Place place) {
        if (place.kind() != Kind.LAYER) {
            known.add(knownAt(service, place));
        }
    }

    /** Nobody can write into the settings of a container, but they have the name of the service. */
    private Known knownAt(String service, Place place) {
        Marker marker = place.kind() == Kind.SETTINGS ? settingOf(service) : planted;
        return new Known(place.kind(), place.name(), marker.name());
    }

    private static Marker settingOf(String service) {
        return new Marker(
                "setting-" + service, "\"com.docker.compose.service\": \"" + service + "\"");
    }

    private Place openFiles(String service, String container) throws IOException {
        return WITH_A_VOLUME.contains(service)
                ? OpenFiles.deletedOf(container, planted)
                : OpenFiles.of(container, planted);
    }

    private static String folderOf(Place volume) {
        return volume.name().substring(volume.name().indexOf(':') + 1);
    }

    /**
     * The database and the storage can write at each moment, and then a copy of a file is not
     * whole. So the container stands still while Docker copies its volume, for about a second.
     */
    private static Place still(String container, Place volume) {
        return new Place(
                volume.kind(),
                volume.name(),
                () -> {
                    Path copy = Files.createTempFile("TEST-volume", ".tar");
                    Docker.run("pause", container);
                    try (InputStream content = volume.source().open()) {
                        Files.copy(content, copy, StandardCopyOption.REPLACE_EXISTING);
                    } finally {
                        Docker.run("unpause", container);
                    }
                    return Files.newInputStream(copy, StandardOpenOption.DELETE_ON_CLOSE);
                });
    }
}
