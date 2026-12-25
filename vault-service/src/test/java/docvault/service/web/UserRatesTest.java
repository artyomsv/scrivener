package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** L24 with a clock that the test moves. RequestRateTest asks the running service. */
@Covers("NFR-14")
class UserRatesTest {

    private static final int RATE = 20;
    private static final int PEAK = 60;
    private static final String A = "TEST-a";
    private static final String B = "TEST-b";
    private static final Duration SECOND = Duration.ofSeconds(1);

    /** Near the end of the numbers, because the clock of Java may start anywhere. */
    private long now = Long.MAX_VALUE - SECOND.toNanos();

    private final UserRates rates = new UserRates(RATE, () -> now);

    @Test
    void afterThePeakTheNextRequestIsRefused() {
        assertEquals(PEAK, takeAll(A));
        assertFalse(rates.take(A));
    }

    @Test
    void anotherUserIsNotSlowed() {
        takeAll(A);

        assertEquals(PEAK, takeAll(B));
    }

    @Test
    void theBucketFillsWithTheRate() {
        takeAll(A);

        move(SECOND.dividedBy(RATE).minusNanos(1));
        assertFalse(rates.take(A));
        move(Duration.ofNanos(1));
        assertEquals(1, takeAll(A));
        move(SECOND);
        assertEquals(RATE, takeAll(A));
    }

    /** Else a client that never waits would stay refused. */
    @Test
    void aRefusedRequestTakesNothing() {
        takeAll(A);
        for (int request = 0; request < 10 * PEAK; request++) {
            assertFalse(rates.take(A));
        }

        move(SECOND);

        assertEquals(RATE, takeAll(A));
    }

    @Test
    void theUsualRateIsNeverRefused() {
        for (int request = 0; request < 10 * PEAK; request++) {
            assertTrue(rates.take(A));
            move(SECOND.dividedBy(RATE));
        }
    }

    @Test
    void aBucketNeverHoldsMoreThanThePeak() {
        takeAll(A);

        move(Duration.ofHours(1));

        assertEquals(PEAK, takeAll(A));
    }

    /** The bucket of A is full after 3 seconds, and that of B a moment later. */
    @Test
    void aCounterThatIsNotUsedIsDeleted() {
        takeAll(A);
        move(Duration.ofMillis(1));
        takeAll(B);
        assertEquals(2, rates.users());

        move(Duration.ofSeconds(3).minusMillis(1));
        assertTrue(rates.take("TEST-c"));

        assertEquals(2, rates.users());
        assertEquals(PEAK, takeAll(A));
        assertEquals(PEAK - 1, takeAll(B));
    }

    @Test
    void manyUsersDoNotFillTheMemory() {
        takeAll(A);
        for (int user = 0; user < 3 * UserRates.MOST_USERS; user++) {
            assertTrue(rates.take("TEST-" + user));
            assertTrue(rates.users() <= UserRates.MOST_USERS);
        }

        // The place came from the users with one request, not from the one with the most.
        assertFalse(rates.take(A));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, UserRates.MOST_RATE + 1})
    void aRateThatMakesNoSenseIsRefused(int rate) {
        assertThrows(IllegalArgumentException.class, () -> new UserRates(rate, () -> now));
    }

    private void move(Duration time) {
        now += time.toNanos();
    }

    /** The number of requests until the first refusal. */
    private int takeAll(String sub) {
        int taken = 0;
        while (taken <= PEAK && rates.take(sub)) {
            taken++;
        }
        return taken;
    }
}
