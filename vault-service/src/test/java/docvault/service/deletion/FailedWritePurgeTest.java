package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.document.TestUploads.Rows;
import docvault.service.log.LogLines;
import docvault.service.storage.StoreFault;
import io.vertx.core.json.JsonObject;
import java.time.Duration;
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

        assertEquals(ObjectPurge.MINUTE, purge.step());

        assertGone(once);
    }

    @Test
    void afterAFaultTheNextSmallRoundComesInFiveMinutes() {
        Rows failed = test.failed(user, 0);
        Rows once = test.marked(user, 0);
        test.store.fault = Optional.of(StoreFault.UNREACHABLE);
        assertEquals(Duration.ofMinutes(5), purge.step());
        assertStays("DELETE_PENDING", failed);

        test.store.fault = Optional.empty();
        assertEquals(ObjectPurge.MINUTE, purge.step());

        assertGone(failed);
        assertStays("DELETE_PENDING", once);
    }

    /** Here the delete list has the fault. The failed files have nothing to do with it. */
    @Test
    void theSmallRoundsGoOnWhileTheDailyOneWaitsAfterItsFault() {
        ObjectPurge next = test.purge(test.store, test.list, hasTheLock::get);
        test.list.fault = Optional.of(StoreFault.ACCESS_DENIED);
        assertEquals(ObjectPurge.MINUTE, next.step());
        Rows failed = test.failed(user, 0);

        assertEquals(ObjectPurge.MINUTE, next.step());
        assertGone(failed);

        for (int minute = 2; minute < ObjectPurge.PAUSE_AFTER_A_FAULT.toMinutes(); minute++) {
            assertEquals(List.of(), LogLines.of(next::step));
        }
        assertEquals(List.of("object_purge_failed"), events(LogLines.of(next::step)));
    }

    @Test
    void aLongFaultHasOneLineAtItsStartAndOneAtItsEnd() {
        test.failed(user, 0);
        Rows broken = test.failed(user, 0);
        test.store.broken = Optional.of(broken.name());

        List<JsonObject> start = LogLines.of(purge::step);
        List<JsonObject> middle = LogLines.of(purge::step);
        test.store.broken = Optional.empty();
        List<JsonObject> end = LogLines.of(purge::step);
        List<JsonObject> after = LogLines.of(purge::step);

        assertEquals(List.of("object_purge_failed"), events(start));
        assertEquals(List.of(), middle);
        assertEquals(List.of("object_purge_ended"), events(end));
        assertEquals(2, end.getFirst().getInteger("count"));
        assertEquals(List.of(), after);
    }

    @Test
    void anotherCodeOfALongFaultHasALineToo() {
        test.failed(user, 0);
        test.store.fault = Optional.of(StoreFault.UNREACHABLE);
        List<JsonObject> first = LogLines.of(purge::step);
        test.store.fault = Optional.of(StoreFault.ACCESS_DENIED);
        List<JsonObject> other = LogLines.of(purge::step);
        List<JsonObject> same = LogLines.of(purge::step);

        assertEquals("unreachable", first.getFirst().getString("failureCode"));
        assertEquals("access_denied", other.getFirst().getString("failureCode"));
        assertEquals(List.of(), same);
    }

    private static List<String> events(List<JsonObject> lines) {
        return lines.stream().map(line -> line.getString("event")).toList();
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
