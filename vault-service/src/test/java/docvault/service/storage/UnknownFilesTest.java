package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.log.LogLines;
import io.vertx.core.json.JsonObject;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Which files count as files without a row, and when a person must look (docs/spec/02, section
 * 12.3). A result is "event files withoutRow due otherKeys failureCode".
 */
@Covers("NFR-55")
class UnknownFilesTest {

    private static final Instant NOW = MemoryGarbageRows.NOW;
    private static final Duration OLD = Duration.ofDays(8);
    private static final Duration YOUNG = Duration.ofDays(6);

    private static final Set<String> FIELDS =
            Set.of(
                    "ts",
                    "level",
                    "service",
                    "version",
                    "event",
                    "files",
                    "withoutRow",
                    "due",
                    "otherKeys",
                    "leftOut",
                    "failureCode");

    private final MemoryFileList bucket = new MemoryFileList();
    private final MemoryGarbageRows rows = new MemoryGarbageRows();

    /** A deletion would be a fault: the flag is off in this class. */
    private final UnknownFiles files =
            new UnknownFiles(
                    rows,
                    () -> bucket,
                    () -> {
                        throw new IllegalStateException("nothing may be deleted");
                    });

    @ParameterizedTest
    @CsvSource({"0, 3", "15, 3", "399, 3", "400, 4", "1999, 19", "2000, 20", "100000, 20"})
    void theBrakePermitsThreeFilesOrOnePercentUpToTwenty(long all, long permitted) {
        assertEquals(permitted, UnknownFiles.permitted(all));
    }

    /** 15 files and an old database: the rule must stop long before all of them. */
    @Test
    void threeFilesWithoutARowAreCountedAndTheFourthStops() {
        addKnown(12);
        addUnknown(3, OLD);
        assertEquals("object_garbage_counted 15 3 3 0 null", counted());

        addUnknown(1, OLD);
        assertEquals("object_garbage_stopped 16 4 4 0 too_many", counted());
    }

    /** A person hears of them before the first one is old enough. */
    @Test
    void youngFilesStopTooButAreNotDue() {
        addKnown(1);
        addUnknown(4, YOUNG);

        assertEquals("object_garbage_stopped 5 4 0 0 too_many", counted());
    }

    @Test
    void onlyAFileOlderThanSevenDaysIsDue() {
        addKnown(1);
        add(Duration.ofDays(7));
        add(Duration.ofDays(7).plusSeconds(1));

        assertEquals("object_garbage_counted 3 2 1 0 null", counted());
    }

    /** After a restore the marker is new. */
    @Test
    void nothingIsDueForThirtyFiveDaysAfterTheMarker() {
        addKnown(1);
        addUnknown(2, OLD);

        bucket.markedAt = NOW.minus(Duration.ofDays(35));
        assertEquals("object_garbage_counted 3 2 0 0 null", counted());
        bucket.markedAt = NOW.minus(Duration.ofDays(35)).minusSeconds(1);
        assertEquals("object_garbage_counted 3 2 2 0 null", counted());
    }

    @Test
    void aKeyOfAnotherFormIsOnlyANumber() {
        addKnown(1);
        bucket.otherKeys = 30;

        assertEquals("object_garbage_counted 1 0 0 30 null", counted());
    }

    /** The row comes before the first byte, and this upload begins while the list is read. */
    @Test
    void aRunningUploadHasItsRow() {
        addKnown(3);
        bucket.beforePage =
                page -> {
                    if (page == 2) {
                        addKnown(1);
                    }
                };
        addUnknown(1, OLD);

        assertEquals("object_garbage_counted 5 1 1 0 null", counted());
    }

    /** A user deletes three documents between the list and the question to the database. */
    @Test
    void aFileThatIsDeletedMeanwhileDoesNotCount() {
        addKnown(3);
        rows.beforeQuestion =
                () -> {
                    bucket.files.clear();
                    rows.names.clear();
                };

        assertEquals("object_garbage_counted 3 0 0 0 null", counted());
    }

    /** The first page alone would look like a small bucket in which all is well. */
    @Test
    void aListThatBreaksAtItsSecondPageGivesNoNumbers() {
        addKnown(4);
        bucket.beforePage =
                page -> {
                    if (page == 2) {
                        throw new ObjectStoreException(StoreFault.UNREACHABLE);
                    }
                };

        List<JsonObject> lines = LogLines.of(() -> assertFalse(files.count(() -> true)));

        assertEquals(1, lines.size());
        assertEquals("object_garbage_stopped null null null null list_failed", text(lines));
        assertEquals("ERROR", lines.getFirst().getString("level"));
    }

    @Test
    void aDatabaseWithoutACompleteFileStops() {
        rows.hasStored = false;
        addUnknown(1, YOUNG);
        assertEquals("object_garbage_stopped 1 1 0 0 no_rows", counted());

        // The last document of a user goes: its row is still there and names its file.
        bucket.files.clear();
        addKnown(1);
        assertEquals("object_garbage_counted 1 0 0 0 null", counted());
    }

    /** With so many the files are not looked at a second time, and each one still counts. */
    @Test
    void anOldDatabaseWithManyFilesStops() {
        addKnown(1);
        addUnknown(500, OLD);

        assertEquals("object_garbage_stopped 501 500 500 0 too_many", counted());
    }

    /** Another bucket, or a storage that lost its files. */
    @Test
    void anEmptyStorageStopsWhenTheDatabaseKnowsCompleteFiles() {
        assertEquals("object_garbage_stopped 0 0 0 0 storage_empty", counted());

        bucket.otherKeys = 2;
        assertEquals("object_garbage_stopped 0 0 0 2 storage_empty", counted());
    }

    /** Its row leaves the state STORED before its file goes. DeletionStopTest proves this order. */
    @Test
    void theLastDocumentThatGoesDuringTheListIsNoEmptyStorage() {
        addKnown(1);
        bucket.beforePage =
                page -> {
                    rows.hasStored = false;
                    bucket.files.clear();
                };

        assertEquals("object_garbage_counted 0 0 0 0 null", counted());
    }

    @Test
    void aNewInstallationIsEmptyAndGood() {
        rows.hasStored = false;
        assertEquals("object_garbage_counted 0 0 0 0 null", counted());

        // The first upload of all ends after the list was read.
        bucket.beforePage = page -> rows.hasStored = true;
        assertEquals("object_garbage_counted 0 0 0 0 null", counted());
    }

    /** The lock is away for the second page only. The first page alone is no result. */
    @Test
    void aLockThatComesBackMakesNoWholeListOfAHalf() {
        addKnown(4);
        Iterator<Boolean> lock = List.of(true, false, true).iterator();

        assertEquals(List.of(), LogLines.of(() -> assertFalse(files.count(lock::next))));
    }

    @Test
    void withoutTheLockNothingIsSaid() {
        addUnknown(5, OLD);

        assertEquals(List.of(), LogLines.of(() -> assertFalse(files.count(() -> false))));
    }

    private void addKnown(int number) {
        for (int index = 0; index < number; index++) {
            rows.names.add(bucket.add(NOW, OLD));
        }
    }

    /** Its row is missing for as long as the file is there. UnknownFilesWaitTest has the other. */
    private void add(Duration age) {
        rows.since.put(bucket.add(NOW, age), NOW.minus(age));
    }

    private void addUnknown(int number, Duration age) {
        for (int index = 0; index < number; index++) {
            add(age);
        }
    }

    private String counted() {
        List<JsonObject> lines = LogLines.of(() -> assertTrue(files.count(() -> true)));
        assertEquals(1, lines.size());
        assertTrue(FIELDS.containsAll(lines.getFirst().fieldNames()), lines::toString);
        return text(lines);
    }

    private static String text(List<JsonObject> lines) {
        JsonObject line = lines.getFirst();
        return "%s %s %s %s %s %s"
                .formatted(
                        line.getString("event"),
                        line.getInteger("files"),
                        line.getInteger("withoutRow"),
                        line.getInteger("due"),
                        line.getInteger("otherKeys"),
                        line.getString("failureCode"));
    }
}
