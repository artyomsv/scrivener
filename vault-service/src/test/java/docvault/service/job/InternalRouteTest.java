package docvault.service.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.web.Route;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InternalRouteTest {

    private static final UUID JOB = UUID.fromString("00000000-0000-4000-8000-000000000001");

    /** Part 04, section 6. BodyStreamTest takes a shorter time. */
    @Test
    void theServiceWaitsThirtySecondsForASilentSender() {
        InternalServer.Parts parts =
                new InternalServer.Parts(null, null, null, TestServer.EACH_CALLER, Map.of());

        assertEquals(Duration.ofSeconds(30), parts.maxSilence());
    }

    /** Each template of the log that is not under /api belongs to one route here. */
    @Test
    void eachInternalPathOfTheLogIsARoute() {
        List<String> internal =
                Arrays.stream(Route.values())
                        .filter(route -> route != Route.NONE)
                        .map(Route::toString)
                        .filter(path -> !path.startsWith("/api/"))
                        .toList();

        assertEquals(InternalRoute.values().length, internal.size());
        for (String template : internal) {
            String path =
                    template.replace("{jobId}", JOB.toString())
                            .replace("{attempt}", "1")
                            .replace("{number}", "0");
            assertTrue(InternalRoute.of(path).isPresent(), path);
        }
    }

    @Test
    void theIdOfTheJobComesFromThePath() {
        InternalRoute.Match end =
                InternalRoute.of("/internal/jobs/" + JOB + "/attempts/12/end").orElseThrow();

        assertEquals(new InternalRoute.Match(InternalRoute.END, Optional.of(JOB)), end);
        assertEquals(
                new InternalRoute.Match(InternalRoute.CLAIM, Optional.empty()),
                InternalRoute.of("/internal/jobs/claim").orElseThrow());
        assertFalse(InternalRoute.of("/internal/jobs/" + JOB + "/end").isPresent());
    }

    /** The numbers of part 03, section 15, and of L37 and L44. */
    @Test
    void eachRouteHasItsLimit() {
        assertEquals(65_536, InternalRoute.CLAIM.maxBytes());
        assertEquals(65_536, InternalRoute.HEARTBEAT.maxBytes());
        assertEquals(65_536, InternalRoute.END.maxBytes());
        assertEquals(65_536, InternalRoute.RUNNER_HEARTBEAT.maxBytes());
        assertEquals(4_096, InternalRoute.KEY.maxBytes());
        assertEquals(0, InternalRoute.INPUT.maxBytes());
        assertEquals(200_000_000, InternalRoute.OUTPUT.maxBytes());
        assertEquals(16_777_216, InternalRoute.RESULT.maxBytes());
    }
}
