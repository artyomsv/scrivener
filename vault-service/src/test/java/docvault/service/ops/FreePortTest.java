package docvault.service.ops;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** The ports that the tests give to the built service. */
class FreePortTest {

    /** Else another program can take the port before the service opens it. */
    @Test
    void theSystemDoesNotGiveThePortToAnotherProgram() throws Exception {
        // Not readString: it reads one character first, and this file gives its text only once.
        String range =
                Files.readAllLines(Path.of("/proc/sys/net/ipv4/ip_local_port_range")).getFirst();
        int first = Integer.parseInt(range.substring(0, range.indexOf('\t')));

        assertTrue(BuiltService.LAST_PORT < first, range);
    }

    @Test
    void nobodyGetsThePortOfAnother() {
        long different =
                IntStream.range(0, 200)
                        .parallel()
                        .map(number -> BuiltService.freePort())
                        .distinct()
                        .count();

        assertEquals(200, different);
    }

    @Test
    void aUsedPortIsLeftOut() throws Exception {
        int next = BuiltService.freePort() + 1;
        // nosemgrep: unencrypted-socket it only holds the port, no data goes over it
        try (ServerSocket used = new ServerSocket(next)) {
            assertNotEquals(used.getLocalPort(), BuiltService.freePort());
        }
    }
}
