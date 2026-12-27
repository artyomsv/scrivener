package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.log.LogLines;
import io.vertx.core.json.JsonObject;
import java.time.Duration;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** What goes when the flag is on, and what stops it (docs/spec/02, section 12.3). */
@Covers("NFR-55")
class UnknownFilesDeletionTest {

    private static final Duration OLD = Duration.ofDays(8);
    private static final Duration YOUNG = Duration.ofDays(6);
    private static final BooleanSupplier HELD = Boolean.TRUE::booleanValue;

    private final MemoryFileList bucket = new MemoryFileList();
    private final MemoryGarbageRows rows = new MemoryGarbageRows();
    private final MemoryStore store = new MemoryStore();
    private final UnknownFiles files = new UnknownFiles(rows, () -> bucket, () -> store);

    private boolean isGood;

    UnknownFilesDeletionTest() {
        store.afterDelete = bucket.files::remove;
    }

    @Test
    void onlyAnOldFileWithoutARowGoes() {
        ObjectName known = addKnown();
        ObjectName young = add(YOUNG);
        ObjectName old = add(OLD);

        assertEquals(List.of("object_garbage_counted", "object_garbage_deleted 1"), round(true));

        assertTrue(isGood);
        assertTrue(isThere(known));
        assertTrue(isThere(young));
        assertFalse(isThere(old));
        assertEquals(List.of("object_garbage_counted"), round(true));
    }

    @Test
    void withoutTheFlagNothingGoes() {
        addKnown();
        ObjectName old = add(OLD);

        assertEquals(List.of("object_garbage_counted"), round(false));

        assertTrue(isThere(old));
    }

    /** The marker is new after a restore. */
    @Test
    void afterANewMarkerNothingGoes() {
        addKnown();
        ObjectName old = add(OLD);
        bucket.markedAt = MemoryGarbageRows.NOW.minus(Duration.ofDays(34));

        assertEquals(List.of("object_garbage_counted"), round(true));

        assertTrue(isThere(old));
    }

    /** Somebody restores a newer database between the count and the deletion of the second file. */
    @Test
    void aRowThatAppearsBetweenTheCountAndTheDeletionStops() {
        addKnown();
        add(OLD);
        ObjectName second = add(OLD);
        ObjectName third = add(OLD);
        store.beforeDelete = name -> rows.names.add(second);

        assertEquals(
                List.of(
                        "object_garbage_counted",
                        "object_garbage_stopped row_came",
                        "object_garbage_deleted 1"),
                round(true));

        assertTrue(isThere(second));
        assertTrue(isThere(third), "after the stop nothing more goes");
        assertEquals(List.of("object_garbage_stopped not_released"), round(true));
        assertTrue(isThere(third));
    }

    @Test
    void aStopStaysUntilAPersonHasLooked() {
        addKnown();
        List<ObjectName> four = List.of(add(OLD), add(OLD), add(OLD), add(OLD));
        assertEquals(List.of("object_garbage_stopped too_many"), round(true));

        // Now only three are left, and this alone does not end the stop.
        bucket.files.remove(four.getFirst());
        assertEquals(List.of("object_garbage_stopped not_released"), round(true));
        assertEquals(4, bucket.files.size());

        rows.release(3);
        assertEquals(List.of("object_garbage_counted", "object_garbage_deleted 3"), round(true));
        assertEquals(1, bucket.files.size());
    }

    /** The person has seen five. With six, something new has happened. */
    @Test
    void aPersonPermitsOnlyTheNumberThatTheySaw() {
        addKnown();
        List.of(1, 2, 3, 4, 5).forEach(number -> add(OLD));
        assertEquals(List.of("object_garbage_stopped too_many"), round(true));

        rows.release(5);
        add(YOUNG);
        assertEquals(List.of("object_garbage_stopped too_many"), round(true));
        assertEquals(7, bucket.files.size());

        rows.release(6);
        assertEquals(List.of("object_garbage_counted", "object_garbage_deleted 5"), round(true));
        assertEquals(6, rows.state.permitted());

        // Only the young one is left, so the brake has its normal number again.
        assertEquals(List.of("object_garbage_counted"), round(true));
        assertEquals(0, rows.state.permitted());
    }

    /** The person typed 100 for 10. The next count repairs it, and then it shrinks further. */
    @Test
    void aPermissionIsNeverHigherThanTheLastCount() {
        addKnown();
        Stream.of(OLD, YOUNG).forEach(age -> List.of(1, 2, 3, 4, 5).forEach(number -> add(age)));
        rows.release(100);

        assertEquals(List.of("object_garbage_counted", "object_garbage_deleted 5"), round(true));
        assertEquals(10, rows.state.permitted());
        assertEquals(List.of("object_garbage_counted"), round(true));
        assertEquals(5, rows.state.permitted());

        add(YOUNG);
        assertEquals(List.of("object_garbage_stopped too_many"), round(true));
    }

    /** No number of a person permits this: the database knows nothing. */
    @Test
    void anEmptyDatabaseStopsAlsoAfterARelease() {
        rows.hasStored = false;
        ObjectName old = add(OLD);
        rows.release(100);

        assertEquals(List.of("object_garbage_stopped no_rows"), round(true));

        assertTrue(isThere(old));
        assertTrue(rows.state.isStopped());
    }

    /** The lock is away for the second page only. Half a list permits no deletion. */
    @Test
    void halfAListDeletesNothing() {
        addKnown();
        List.of(1, 2, 3).forEach(number -> add(OLD));
        Iterator<Boolean> lock = List.of(true, false, true, true, true, true, true).iterator();

        assertEquals(List.of(), LogLines.of(() -> assertFalse(files.countAndDelete(lock::next))));

        assertEquals(4, bucket.files.size());
    }

    /** The files come back, but a person must still look why they were away. */
    @Test
    void anEmptyStorageStopsUntilAPersonHasLooked() {
        assertEquals(List.of("object_garbage_stopped storage_empty"), round(true));
        addKnown();
        ObjectName old = add(OLD);

        assertEquals(List.of("object_garbage_stopped not_released"), round(true));

        assertTrue(isThere(old));
    }

    /**
     * The first page had two files without a row. The next count starts from zero: else it would
     * see five, and the brake would stop it.
     */
    @Test
    void aListThatBreaksStopsOnlyItsOwnRound() {
        addKnown();
        List.of(1, 2, 3).forEach(number -> add(OLD));
        bucket.beforePage = UnknownFilesDeletionTest::breakAtSecond;
        assertEquals(List.of("object_garbage_stopped list_failed"), round(true));
        assertFalse(isGood);
        assertEquals(4, bucket.files.size());

        bucket.beforePage = page -> {};
        assertEquals(List.of("object_garbage_counted", "object_garbage_deleted 3"), round(true));
        assertEquals(1, bucket.files.size());
    }

    /** L79. A stop is a count too, because its line has the numbers. */
    @Test
    void withoutAFullCountForThreeDaysALineOfItsOwnComes() {
        addKnown();
        List.of(1, 2, 3, 4).forEach(number -> add(OLD));
        bucket.beforePage = UnknownFilesDeletionTest::breakAtSecond;
        rows.countedAt = MemoryGarbageRows.NOW.minus(Duration.ofDays(3));
        assertEquals(List.of("object_garbage_stopped list_failed"), round(true));

        rows.countedAt = rows.countedAt.minusSeconds(1);
        List<String> late =
                List.of("object_garbage_stopped list_failed", "object_garbage_not_counted");
        assertEquals(late, round(true));
        assertEquals(late, round(false));

        bucket.beforePage = page -> {};
        assertEquals(List.of("object_garbage_stopped too_many"), round(true));
        bucket.beforePage = UnknownFilesDeletionTest::breakAtSecond;
        assertEquals(List.of("object_garbage_stopped list_failed"), round(true));
    }

    /** After this the count looks good, so a lost stop would let the other file go. */
    @Test
    void aStopThatTheDatabaseRefusedIsNotLost() {
        addKnown();
        add(OLD);
        ObjectName second = add(OLD);
        ObjectName third = add(OLD);
        store.beforeDelete = name -> rows.names.add(second);
        rows.beforeStop =
                () -> {
                    throw new IllegalStateException("CANARY-database");
                };

        assertEquals(
                List.of(
                        "object_garbage_counted",
                        "object_garbage_stopped row_came",
                        "object_garbage_deleted 1",
                        "object_garbage_stopped list_failed"),
                round(true));
        assertEquals(List.of("object_garbage_stopped list_failed"), round(true));

        rows.beforeStop = () -> {};
        assertEquals(List.of("object_garbage_stopped not_released"), round(true));
        assertTrue(isThere(third));
    }

    /** S3 did not confirm, so the file is still garbage. It is no sign of a wrong database. */
    @Test
    void aFaultOfTheDeletionIsTriedAgain() {
        addKnown();
        ObjectName broken = add(OLD);
        ObjectName other = add(OLD);
        store.broken = Optional.of(broken);
        assertEquals(
                List.of(
                        "object_garbage_counted",
                        "object_garbage_deleted 1",
                        "object_garbage_failed other"),
                round(true));
        assertFalse(isGood);
        assertTrue(isThere(broken));
        assertFalse(isThere(other));
        store.broken = Optional.empty();
        assertEquals(List.of("object_garbage_counted", "object_garbage_deleted 1"), round(true));
        assertTrue(isGood);
    }

    @Test
    void withoutTheLockTheNextFileStays() {
        addKnown();
        List.of(1, 2).forEach(number -> add(OLD));
        boolean[] hasLock = {true};
        store.beforeDelete = name -> hasLock[0] = false;

        LogLines.of(() -> assertFalse(files.countAndDelete(() -> hasLock[0])));

        assertEquals(2, bucket.files.size());
    }

    private ObjectName add(Duration age) {
        ObjectName name = bucket.add(MemoryGarbageRows.NOW, age);
        rows.since.put(name, MemoryGarbageRows.NOW.minus(age));
        return name;
    }

    private ObjectName addKnown() {
        ObjectName name = add(OLD);
        rows.names.add(name);
        return name;
    }

    private static void breakAtSecond(int page) {
        if (page == 2) {
            throw new ObjectStoreException(StoreFault.UNREACHABLE);
        }
    }

    private boolean isThere(ObjectName name) {
        return bucket.files.containsKey(name);
    }

    /** Each line as its event with its code or its number. */
    private List<String> round(boolean mayDelete) {
        List<JsonObject> lines =
                LogLines.of(
                        () -> isGood = mayDelete ? files.countAndDelete(HELD) : files.count(HELD));
        return lines.stream().map(UnknownFilesDeletionTest::text).toList();
    }

    private static String text(JsonObject line) {
        Object end = line.getValue("failureCode", line.getValue("count"));
        return line.getString("event") + (end == null ? "" : " " + end);
    }
}
