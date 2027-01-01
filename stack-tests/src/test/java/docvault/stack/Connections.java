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

    /** 8443, of vault-service and of web. */
    private static final String PORT = ":20FB";

    private static final String LISTENS = "0A";

    /** 1 MiB each. Linux makes a buffer larger when it is used, and then up to this. */
    private static final String LIMIT =
            """
            echo "4096 131072 1048576" >/proc/sys/net/ipv4/tcp_rmem
            echo "4096 16384 1048576" >/proc/sys/net/ipv4/tcp_wmem
            """;

    private Connections() {}

    /**
     * Without this, Linux once took 41 MB of a download into the buffers, so the service had ended
     * before the search. A stopped storage must also leave a part of a file with the service. A
     * container may not change it by itself. So a helper in its network does it. It runs as user 0
     * with only the right NET_ADMIN, without the profile of AppArmor, and with "systempaths" open:
     * else Docker keeps /proc/sys read-only. It has no folder of the container. The setting is over
     * when the container stops.
     */
    static void limitTheBuffers(Containers stack) throws IOException {
        String image = Docker.imageOf(stack.web());
        for (String container : List.of(stack.web(), stack.service(), stack.storage())) {
            Docker.run(
                    "run",
                    "--rm",
                    "--network=container:" + container,
                    "--user=0",
                    "--cap-drop=ALL",
                    "--cap-add=NET_ADMIN",
                    "--security-opt=apparmor=unconfined",
                    "--security-opt=systempaths=unconfined",
                    "--entrypoint=sh",
                    image,
                    "-euc",
                    LIMIT);
        }
    }

    /** Without the port on the computer: behind it is one more program with own buffers. */
    static String addressOfWeb(Containers stack) throws IOException {
        String network = stack.project() + "_edge";
        String format = "{{(index .NetworkSettings.Networks \"" + network + "\").IPAddress}}";
        return Docker.run("inspect", "--format", format, stack.web()).strip();
    }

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
