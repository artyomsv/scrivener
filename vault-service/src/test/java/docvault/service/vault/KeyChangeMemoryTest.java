package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What the work of a key change keeps between two steps, and the size of the next one. */
@Covers("FR-03")
class KeyChangeMemoryTest {

    /** A forgotten field would end a change that must stop. */
    @Test
    void aCopyHasAllFields() throws Exception {
        UUID opening = UUID.randomUUID();
        KeyChangeMemory memory = new KeyChangeMemory(opening, 2, 7);
        List<Object> empty = values(memory);
        memory.phase = KeyChangeMemory.Phase.END;
        memory.place = UUID.randomUUID();
        memory.isSecondTry = true;
        memory.isPlaceFixed = true;
        memory.look = Set.of(UUID.randomUUID());
        memory.afterLook = KeyChangeMemory.Phase.END;
        memory.bad = Set.of(UUID.randomUUID());
        memory.unknown = Set.of(UUID.randomUUID());
        memory.isAlarmTold = true;
        memory.lines = 5;
        memory.stop = Optional.of(KeyChangeStop.Reason.ROWS_LEFT);

        List<Object> full = values(memory);
        for (int field = 0; field < full.size(); field++) {
            boolean isOfTheStart = List.of(opening, 2, 7).contains(full.get(field));
            if (!isOfTheStart) {
                assertNotEquals(empty.get(field), full.get(field), "a field without a test");
            }
        }
        assertEquals(full, values(memory.copy()));
    }

    private static List<Object> values(KeyChangeMemory memory) throws IllegalAccessException {
        List<Object> values = new ArrayList<>();
        for (Field field : KeyChangeMemory.class.getDeclaredFields()) {
            if (!field.isSynthetic() && !Modifier.isStatic(field.getModifiers())) {
                field.setAccessible(true);
                values.add(field.get(memory));
            }
        }
        return values;
    }

    /** A person who saves waits for a step. */
    @ParameterizedTest
    @CsvSource({
        "100, 100, 499, 200",
        "100, 99, 10, 100",
        "100, 100, 500, 100",
        "100, 100, 1001, 50",
        "50, 50, 1001, 50",
        "300, 300, 10, 500",
        "500, 500, 10, 500"
    })
    void theSizeFollowsTheTime(int size, int rows, int millis, int next) {
        KeyChangeRun worker = new KeyChangeRun(null, null, () -> true, 500);

        assertEquals(next, worker.nextSize(size, rows, Duration.ofMillis(millis)));
    }

    /** The database has one more instance that may work. */
    @Test
    void withoutTheLockOfTheInstanceNothingRuns() throws Exception {
        KeyChangeRun worker = new KeyChangeRun(null, null, () -> false, 500);
        VaultId vault = new VaultId(UUID.randomUUID());
        worker.add(vault);

        worker.next();

        Duration wait = worker.queue().waitOf(vault).orElseThrow();
        assertTrue(wait.compareTo(KeyChangeRun.PAUSE) > 0, wait::toString);
        assertTrue(wait.compareTo(KeyChangeRun.SLOW) <= 0, "it has tried: " + wait);
    }
}
