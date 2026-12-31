package docvault.stack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * How many bytes wait in the connections between the client of the test, web and vault-service.
 * Linux tells it for each connection in /proc/net/tcp. So a test can say how much of a file the
 * service has not sent yet.
 */
final class Connections {

    private static final List<String> TABLES = List.of("/proc/net/tcp", "/proc/net/tcp6");

    /** Of vault-service, of web, and of the place where Docker shows web to the computer: 8443. */
    private static final String PORT = ":20FB";

    private static final String LISTENS = "0A";

    private Connections() {}

    /**
     * From the service to the client. In this order, a byte that moves on meanwhile counts twice,
     * and none is missed.
     */
    static long onTheWay(Containers stack) throws IOException {
        long bytes = bytes(ofContainer(stack.service()), true);
        bytes += bytes(ofContainer(stack.web()), true);
        for (String table : TABLES) {
            bytes += bytes(Files.readString(Path.of(table)).lines(), true);
        }
        return bytes;
    }

    /** What the service has given to its connections, and web has not taken. */
    static long unsentOfTheService(Containers stack) throws IOException {
        return bytes(ofContainer(stack.service()), false);
    }

    private static Stream<String> ofContainer(String container) throws IOException {
        return Docker.run("exec", container, "cat", TABLES.getFirst(), TABLES.getLast()).lines();
    }

    /** A line is: number, own address, other address, state, unsent:unread, and more. */
    private static long bytes(Stream<String> lines, boolean withUnread) {
        return lines.map(line -> line.strip().split("\\s+"))
                .filter(words -> words[1].endsWith(PORT) || words[2].endsWith(PORT))
                .filter(words -> !words[3].equals(LISTENS))
                .map(words -> words[4].split(":"))
                .mapToLong(counts ->
                        Long.parseLong(counts[0], 16)
                                + (withUnread ? Long.parseLong(counts[1], 16) : 0))
                .sum();
    }
}
