package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.log.LogLines;
import io.vertx.core.json.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;
import org.junit.jupiter.api.Test;

/** The command of a person who has looked. ObjectPurgeAtStartTest starts it for real. */
@Covers("NFR-55")
class ReleaseGarbageTest {

    private final List<Integer> released = new ArrayList<>();

    @Test
    void itPermitsTheNumberOfThePerson() {
        assertEquals("0 object_garbage_released 12", run(released::add, "12"));
        assertEquals("0 object_garbage_released 0", run(released::add, "0"));
        assertEquals(List.of(12, 0), released);
    }

    @Test
    void anotherFormIsRefused() {
        for (List<String> words :
                List.of(
                        List.<String>of(),
                        List.of(""),
                        List.of("-1"),
                        List.of("012"),
                        List.of("1000000"),
                        List.of("CANARY-a"),
                        List.of("1", "2"))) {
            assertEquals(
                    "1 object_garbage_release_failed command_not_valid",
                    run(released::add, words.toArray(String[]::new)));
        }
        assertEquals(List.of(), released);
    }

    @Test
    void withoutAStopNothingIsPermitted() {
        assertEquals("1 object_garbage_release_failed not_stopped", run(number -> false, "5"));
    }

    @Test
    void aFaultOfTheDatabaseIsNoRelease() {
        assertEquals(
                "1 object_garbage_release_failed database_refused",
                run(
                        number -> {
                            throw new IllegalStateException("CANARY-text");
                        },
                        "5"));
        int[] exitCode = {0};
        List<JsonObject> lines =
                LogLines.of(() -> exitCode[0] = ReleaseGarbage.run(Map.of(), List.of("5")));
        assertEquals(1, exitCode[0]);
        assertEquals("database_config_not_valid", lines.getFirst().getString("failureCode"));
    }

    private static String run(IntPredicate release, String... words) {
        int[] exitCode = {-1};
        List<JsonObject> lines =
                LogLines.of(() -> exitCode[0] = ReleaseGarbage.run(List.of(words), release));
        assertEquals(1, lines.size());
        JsonObject line = lines.getFirst();
        return exitCode[0]
                + " "
                + line.getString("event")
                + " "
                + line.getValue("failureCode", line.getValue("count"));
    }
}
