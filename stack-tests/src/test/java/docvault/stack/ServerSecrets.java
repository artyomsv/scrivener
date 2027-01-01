package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * The secrets of a running stack outside of its databases. No secret has its name here, so a new
 * one is tried without a change of a test.
 */
final class ServerSecrets {

    /** The variables, the command and the labels of a container, one in a line. */
    private static final String SETTINGS =
            "{{range .Config.Env}}{{println .}}{{end}}{{range .Config.Entrypoint}}{{println"
                    + " .}}{{end}}{{range .Config.Cmd}}{{println .}}{{end}}{{range"
                    + " .Config.Labels}}{{println .}}{{end}}";

    /** Files and folders of the server that a container can read. A secret of Compose is one. */
    private static final String MOUNTS =
            "{{range .Mounts}}{{if eq .Type \"bind\"}}{{println .Source}}{{end}}{{end}}";

    private ServerSecrets() {}

    /** The content of each file and the settings of each container, also of one that has ended. */
    static List<byte[]> of(Path folder, String project) throws IOException {
        List<Path> mounted = new ArrayList<>();
        List<byte[]> settings = new ArrayList<>();
        for (String container : Docker.containers(project)) {
            settings.add(Docker.run("inspect", "--format", SETTINGS, container).getBytes(UTF_8));
            Docker.run("inspect", "--format", MOUNTS, container)
                    .lines()
                    .filter(line -> !line.isBlank())
                    .map(Path::of)
                    .forEach(mounted::add);
        }
        List<byte[]> all = new ArrayList<>(files(folder, mounted).values());
        all.addAll(settings);
        return all;
    }

    /** All files that init.sh made, and more files and folders. Each file comes once. */
    static Map<Path, byte[]> files(Path folder, Collection<Path> more) throws IOException {
        List<Path> places = new ArrayList<>(more);
        places.add(folder.resolve("secrets"));
        places.add(folder.resolve(".env"));
        Map<Path, byte[]> files = new TreeMap<>();
        for (Path place : places) {
            try (Stream<Path> below = Files.walk(place.toRealPath())) {
                for (Path file : below.filter(Files::isRegularFile).toList()) {
                    files.put(file, Files.readAllBytes(file));
                }
            }
        }
        return files;
    }
}
