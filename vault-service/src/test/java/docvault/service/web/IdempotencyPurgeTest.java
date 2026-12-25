package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.service.log.LogLines;
import io.vertx.core.json.JsonObject;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** When the purge works. IdempotencyDaoTest has its statement, PurgeAtStartTest the real start. */
@Covers("NFR-05")
class IdempotencyPurgeTest {

    private static final int PART = IdempotencyPurge.PART;

    /** The number of deleted rows of each part that still comes. */
    private final Deque<Integer> parts = new ArrayDeque<>();

    @Test
    void itDeletesPartAfterPartUntilOneIsNotFull() {
        parts.addAll(List.of(PART, PART, 1, PART));

        assertEquals(IdempotencyPurge.DAY, purge(true).round());

        assertEquals(List.of(PART), List.copyOf(parts));
    }

    @Test
    void onlyTheInstanceWithTheLockDeletes() {
        parts.add(0);

        assertEquals(IdempotencyPurge.PAUSE_WITHOUT_THE_LOCK, purge(false).round());

        assertEquals(1, parts.size());
    }

    @Test
    void aFaultIsInTheLogWithoutItsMessageAndTheNextRoundWorks() {
        AtomicReference<Duration> pause = new AtomicReference<>();
        IdempotencyPurge failing =
                new IdempotencyPurge(
                        () -> {
                            if (parts.isEmpty()) {
                                throw new IllegalStateException("CANARY-message");
                            }
                            return parts.remove();
                        },
                        () -> true);

        List<JsonObject> lines = LogLines.of(() -> pause.set(failing.round()));

        assertEquals(IdempotencyPurge.PAUSE_AFTER_A_FAULT, pause.get());
        assertEquals("idempotency_purge_failed", lines.getFirst().getString("event"));
        assertFalse(lines.toString().contains("CANARY-"), lines::toString);
        parts.add(0);
        assertEquals(IdempotencyPurge.DAY, failing.round());
    }

    private IdempotencyPurge purge(boolean hasLock) {
        return new IdempotencyPurge(parts::remove, () -> hasLock);
    }
}
