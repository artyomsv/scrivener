package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The vaults take turns, and none is lost (docs/spec/01, section 16.1). */
@Covers("FR-03")
class KeyChangeQueueTest {

    private static final VaultId ONE = new VaultId(UUID.randomUUID());
    private static final VaultId OTHER = new VaultId(UUID.randomUUID());
    private static final Duration LONG = Duration.ofHours(1);

    private final KeyChangeQueue queue = new KeyChangeQueue();

    @Test
    void aVaultThatWaitsDoesNotHoldAnotherOne() throws Exception {
        queue.add(ONE, LONG);
        queue.add(OTHER, Duration.ZERO);

        assertEquals(OTHER, queue.take());
        assertTrue(queue.waitOf(OTHER).isEmpty());
        assertTrue(queue.waitOf(ONE).orElseThrow().compareTo(LONG.dividedBy(2)) > 0);
    }

    /** An unlock during a long wait begins the work at once. */
    @Test
    void theEarlierOfTwoTimesCounts() throws Exception {
        queue.add(ONE, LONG);
        queue.add(ONE, Duration.ZERO);
        queue.add(ONE, LONG);

        assertEquals(ONE, queue.take());
        assertTrue(queue.waitOf(ONE).isEmpty(), "it is there two times");
    }

    @Test
    void aVaultComesAfterItsWait() throws Exception {
        long start = System.nanoTime();
        queue.add(ONE, Duration.ofMillis(50));

        assertEquals(ONE, queue.take());
        assertTrue(System.nanoTime() - start >= Duration.ofMillis(50).toNanos());
    }

    @Test
    void theFirstOneThatCameIsTheFirstOneThatGoes() throws Exception {
        queue.add(ONE, Duration.ZERO);
        Thread.sleep(2);
        queue.add(OTHER, Duration.ZERO);

        assertEquals(ONE, queue.take());
        assertEquals(OTHER, queue.take());
    }
}
