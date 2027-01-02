package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;

import docvault.stack.Place.Kind;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.lang.ProcessBuilder.Redirect;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The places of containers that the command "docker" can read. */
final class Docker {

    /** The kinds of places that a container has. */
    static final Set<Kind> KINDS = Set.of(Kind.LOG, Kind.LAYER, Kind.VOLUME, Kind.SETTINGS);

    private static final String MOUNTS =
            "{{range .Mounts}}{{println .Type \"|\" .Name \"|\" .Destination}}{{end}}";

    /**
     * Writes one marker into each kind of place, and none of them as plain text in the first two.
     */
    private static final String CONTROL =
            """
            printf 'TEST %s\\n' "$1" | base64 -w 0
            echo
            printf %s "$2" | gzip >/test-volume/TEST-control.gz
            printf %s "$3" >/TEST-control
            """;

    private static final String SQL =
            """
            PGPASSWORD=$(cat /run/secrets/db_superuser) exec psql -X -q -w -At -v ON_ERROR_STOP=1 \\
              -h /run/postgresql -U postgres -d "$2" -c "$1"
            """;

    private Docker() {}

    static InputStream log(String container) throws IOException {
        return open(true, "logs", container);
    }

    /** Writes a marker into a folder of a running container that is in its memory. */
    static void writeToMemory(String container, String folder, Marker marker) throws IOException {
        run(
                "exec",
                container,
                "sh",
                "-euc",
                "printf %s \"$2\" >\"$1/TEST-control\"",
                "sh",
                folder,
                marker.text());
    }

    /** Writes a marker as a line into the log of a running container, as its first process does. */
    static void writeToLog(String container, Marker marker) throws IOException {
        run("exec", container, "sh", "-euc", "echo \"$1\" >/proc/1/fd/1", "sh", marker.text());
    }

    /** Docker cannot copy such a folder, and it is empty after a stop. */
    static Place memoryOf(String container, String folder) throws IOException {
        return new Place(
                Kind.LAYER,
                nameOf(container) + ":" + folder,
                () -> open(false, "exec", container, "tar", "-c", "-f", "-", folder));
    }

    /** Asks the database of the app as its superuser, who sees the rows of all people. */
    static String ask(String postgres, String question) throws IOException {
        return ask(postgres, "docvault", question);
    }

    /** The same for another database. */
    static String ask(String postgres, String database, String question) throws IOException {
        return run("exec", postgres, "bash", "-euc", SQL, "sql", question, database).strip();
    }

    /**
     * The server ends all its processes after the hard end of one of them, and starts again. The
     * container goes on.
     */
    static void crash(String postgres) throws IOException {
        String process =
                ask(
                        postgres,
                        "SELECT pid FROM pg_stat_activity WHERE backend_type = 'checkpointer'");
        run("exec", postgres, "bash", "-c", "kill -KILL \"$1\"", "sh", process);
    }

    /** All containers of a stack, also those that have ended. */
    static List<String> containers(String project) throws IOException {
        return lines(
                "ps",
                "--all",
                "--quiet",
                "--filter",
                "label=com.docker.compose.project=" + project);
    }

    static String nameOf(String container) throws IOException {
        return run("inspect", "--format", "{{.Name}}", container).strip().substring(1);
    }

    static String imageOf(String container) throws IOException {
        return run("inspect", "--format", "{{.Image}}", container).strip();
    }

    /**
     * Then the files of the volumes no longer change, and each service has written its last data.
     */
    static void stop(List<String> containers) throws IOException {
        run("stop", containers);
    }

    /** Starts a helper container that holds the marker of each kind of place, and has ended. */
    static String withMarkers(String image, Map<Kind, Marker> markers) throws IOException {
        String container =
                run(
                                "create",
                                "--pull=never",
                                "--network=none",
                                "--volume=/test-volume",
                                "--label=test=" + markers.get(Kind.SETTINGS).text(),
                                "--entrypoint=sh",
                                image,
                                "-euc",
                                CONTROL,
                                "sh",
                                markers.get(Kind.LOG).text(),
                                markers.get(Kind.VOLUME).text(),
                                markers.get(Kind.LAYER).text())
                        .strip();
        run("start", "--attach", container);
        return container;
    }

    static void remove(String container) throws IOException {
        run("rm", "--force", "--volumes", container);
    }

    static List<Place> places(List<String> containers) throws IOException {
        List<Place> places = new ArrayList<>();
        Set<String> volumes = new HashSet<>();
        for (String container : containers) {
            String name = nameOf(container);
            places.add(new Place(Kind.LOG, name, () -> log(container)));
            places.add(new Place(Kind.SETTINGS, name, () -> open(false, "inspect", container)));
            Set<String> mounted = new HashSet<>();
            for (String line : lines("inspect", "--format", MOUNTS, container)) {
                String[] mount = line.split(" \\| ", 3);
                mounted.add(mount[2]);
                if (mount[0].equals("volume") && volumes.add(mount[1])) {
                    places.add(files(Kind.VOLUME, container, name, mount[2]));
                }
            }
            for (String path : ownFiles(lines("diff", container))) {
                if (!mounted.contains(path)) {
                    places.add(files(Kind.LAYER, container, name, path));
                }
            }
        }
        return places;
    }

    /**
     * The new and changed files, from lines such as "A /tmp/TEST". A folder counts only when no
     * other line is inside of it: Docker copies a folder with all files of the image in it.
     */
    static List<String> ownFiles(List<String> changes) {
        Set<String> folders = new HashSet<>();
        for (String change : changes) {
            String path = change.substring(2);
            for (int end = path.lastIndexOf('/'); end > 0; end = path.lastIndexOf('/', end - 1)) {
                folders.add(path.substring(0, end));
            }
        }
        return changes.stream()
                .filter(change -> !change.startsWith("D "))
                .map(change -> change.substring(2))
                .filter(path -> !folders.contains(path))
                .toList();
    }

    private static Place files(Kind kind, String container, String name, String path) {
        return new Place(
                kind, name + ":" + path, () -> open(false, "cp", container + ":" + path, "-"));
    }

    private static List<String> lines(String... words) throws IOException {
        return run(words).lines().filter(line -> !line.isBlank()).toList();
    }

    private static String run(String word, List<String> more) throws IOException {
        List<String> words = new ArrayList<>(more);
        words.addFirst(word);
        return run(words.toArray(String[]::new));
    }

    static String run(String... words) throws IOException {
        try (InputStream output = open(false, words)) {
            return new String(output.readAllBytes(), UTF_8);
        }
    }

    /** The output of the command. Its end throws when the command was not successful. */
    static InputStream open(boolean withErrors, String... words) throws IOException {
        List<String> command = new ArrayList<>(List.of(words));
        command.addFirst("docker");
        // nosemgrep: command-injection-process-builder the words are our own, and there is no shell
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(withErrors);
        if (!withErrors) {
            builder.redirectError(Redirect.INHERIT);
        }
        Process process = builder.start();
        process.getOutputStream().close();
        return new Output(process);
    }

    private static final class Output extends FilterInputStream {

        private final Process process;

        Output(Process process) {
            super(process.getInputStream());
            this.process = process;
        }

        @Override
        public int read() throws IOException {
            return checked(super.read());
        }

        @Override
        public int read(byte[] bytes, int from, int length) throws IOException {
            return checked(super.read(bytes, from, length));
        }

        @Override
        public void close() throws IOException {
            super.close();
            process.destroy();
        }

        private int checked(int result) throws IOException {
            if (result < 0 && exitCode() != 0) {
                throw new IOException("docker ended with the exit code " + exitCode());
            }
            return result;
        }

        private int exitCode() throws InterruptedIOException {
            try {
                return process.waitFor();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException();
            }
        }
    }
}
