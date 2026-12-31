package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

/** The event of a deletion reaches the round in the running service. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("NFR-55")
class WakeUpTest {

    @Inject DeletionRun run;
    @Inject Event<RowsGone> gone;

    /** No round runs by itself in a test, so the wake-up stays. */
    @Test
    void theEventWakesTheRound() {
        int before = run.wakeUps.availablePermits();

        gone.fire(new RowsGone());

        assertEquals(before + 1, run.wakeUps.availablePermits());
    }
}
