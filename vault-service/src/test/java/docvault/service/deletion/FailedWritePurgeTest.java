package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.document.TestUploads.Rows;
import docvault.service.storage.StoreFault;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The small round between two daily ones: files that were never complete go within a minute. */
@Covers({"FR-20", "NFR-24", "NFR-55"})
class FailedWritePurgeTest {

    private final TestPurge test = new TestPurge();
    private final AtomicBoolean hasTheLock = new AtomicBoolean(true);
    private final ObjectPurge purge = test.purge(test.store, test.list, hasTheLock::get);
    private final String user = test.users.add();

    /** The daily round comes first, so each next step is a small one. */
    FailedWritePurgeTest() {
        assertEquals(ObjectPurge.MINUTE, purge.step());
    }

    @AfterEach
    void close() {
        test.close();
    }

    @Test
    void aFileThatWasNeverCompleteGoesWhenItsTimeIsOver() {
        Rows young = test.failed(user, 1);
        Rows over = test.failed(user, 0);
        Rows broken = test.unfinished(user, 61);
        Rows running = test.unfinished(user, 59);

        assertEquals(ObjectPurge.MINUTE, purge.step());

        assertGone(over);
        assertGone(broken);
        assertStays("DELETE_PENDING", young);
        assertStays("WRITING", running);
    }

    @Test
    void aFileThatWasCompleteOnceWaitsForTheDailyRound() {
        Rows once = test.marked(user, 0);
        for (int minute = 1; minute < ObjectPurge.DAY.toMinutes(); minute++) {
            assertEquals(ObjectPurge.MINUTE, purge.step());
        }
        assertStays("DELETE_PENDING", once);

        purge.step();
        assertEquals(ObjectPurge.MINUTE, purge.step());

        assertGone(once);
    }

    @Test
    void afterAFaultTheNextRoundIsTheDailyOneAnHourLater() {
        Rows failed = test.failed(user, 0);
        Rows once = test.marked(user, 0);
        test.store.fault = Optional.of(StoreFault.UNREACHABLE);
        assertEquals(ObjectPurge.PAUSE_AFTER_A_FAULT, purge.step());
        assertStays("DELETE_PENDING", failed);

        test.store.fault = Optional.empty();
        assertEquals(ObjectPurge.MINUTE, purge.step());

        assertGone(failed);
        assertGone(once);
    }

    @Test
    void withoutTheLockNothingGoes() {
        Rows failed = test.failed(user, 0);
        Rows broken = test.unfinished(user, 61);
        hasTheLock.set(false);
        purge.step();
        assertStays("DELETE_PENDING", failed);
        assertStays("WRITING", broken);

        hasTheLock.set(true);
        purge.step();
        assertGone(failed);
        assertGone(broken);
    }

    private void assertGone(Rows file) {
        assertEquals(List.of(), test.state(user, file));
        assertFalse(test.isInStorage(file));
    }

    private void assertStays(String state, Rows file) {
        assertEquals(List.of(state), test.state(user, file));
        assertTrue(test.isInStorage(file));
    }
}
