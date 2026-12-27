package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.log.LogLines;
import io.vertx.core.json.JsonObject;
import java.time.Duration;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** The wait of a file starts when its row is missing (docs/spec/02, section 12.3). */
@Covers("NFR-55")
class UnknownFilesWaitTest {

    private static final Duration OLD = Duration.ofDays(300);

    private final MemoryFileList bucket = new MemoryFileList();
    private final MemoryGarbageRows rows = new MemoryGarbageRows();
    private final MemoryStore store = new MemoryStore();
    private final UnknownFiles files = new UnknownFiles(rows, () -> bucket, () -> store);

    UnknownFilesWaitTest() {
        store.afterDelete = bucket.files::remove;
        rows.names.add(add());
    }

    /** Three are no reason to stop, so only the wait gives a person the time to see it. */
    @Test
    void threeOldFilesThatLoseTheirRowsStayForSevenDays() {
        List<ObjectName> papers = List.of(add(), add(), add());
        rows.names.addAll(papers);
        assertEquals("0 0 0", round());

        papers.forEach(rows.names::remove);
        assertEquals("3 0 0", round());
        days(7);
        assertEquals(4, bucket.files.size());

        rows.now = rows.now.plusSeconds(1);
        assertEquals("3 3 0", round());
        assertEquals(1, bucket.files.size());
    }

    /** Somebody wrote the file again, so the wait of its name says too little. */
    @Test
    void aFileYoungerThanSevenDaysStaysAlsoWhenItsRowIsMissingForLonger() {
        ObjectName paper = add();
        round();
        bucket.files.put(paper, rows.now.plus(Duration.ofDays(2)));
        days(7);

        rows.now = rows.now.plus(Duration.ofDays(1));
        assertEquals("1 0 0", round());
        assertTrue(bucket.files.containsKey(paper), "8 days without a row, but only 6 days old");

        rows.now = rows.now.plus(Duration.ofDays(1)).plusSeconds(1);
        assertEquals("1 1 0", round());
        assertFalse(bucket.files.containsKey(paper));
    }

    @Test
    void aRowThatComesBackEndsTheWait() {
        ObjectName paper = add();
        round();
        days(6);

        rows.names.add(paper);
        assertEquals("0 0 0", round());
        rows.names.remove(paper);
        round();
        days(7);

        assertTrue(bucket.files.containsKey(paper), "the second loss waits from its own start");
    }

    /** Nobody knows what was between the two counts. */
    @Test
    void aGapBetweenTheCountsStartsTheWaitAnew() {
        ObjectName paper = add();
        round();
        days(5);

        rows.now = rows.now.plus(Duration.ofDays(2)).plusSeconds(1);
        assertEquals("1 0 0", round());
        days(7);

        assertTrue(bucket.files.containsKey(paper));
    }

    @Test
    void twoDaysWithoutACountAreNoGap() {
        ObjectName paper = add();
        round();
        for (int count = 0; count < 4; count++) {
            rows.now = rows.now.plus(Duration.ofDays(2));
            round();
        }

        assertFalse(bucket.files.containsKey(paper));
    }

    /** The list breaks before the page with the file. This is no sign that the file is gone. */
    @Test
    void aBrokenCountKeepsTheTimes() {
        List.of(1, 2).forEach(number -> rows.names.add(add()));
        ObjectName paper = add();
        round();
        days(6);

        bucket.beforePage =
                page -> {
                    if (page == 2) {
                        throw new ObjectStoreException(StoreFault.UNREACHABLE);
                    }
                };
        LogLines.of(() -> assertFalse(files.countAndDelete(() -> true)));
        assertTrue(rows.since.containsKey(paper));
        bucket.beforePage = page -> {};
        rows.now = rows.now.plus(Duration.ofDays(1)).plusSeconds(1);
        round();

        assertFalse(bucket.files.containsKey(paper));
    }

    @Test
    void theWaitGoesOnDuringAStop() {
        List.of(1, 2, 3, 4).forEach(number -> add());
        assertEquals("4 0 0 too_many", round());
        days(7);
        rows.now = rows.now.plusSeconds(1);
        assertEquals("4 4 0 too_many", round());
        assertEquals(4, rows.withoutRow);

        rows.release(4);
        assertEquals("4 4 0", round());

        assertEquals(1, bucket.files.size());
    }

    /** L81. A new name never takes the place of one that waits, and gets its own time later. */
    @Test
    void whenAllPlacesAreTakenANewNameWaitsOutside() {
        List<ObjectName> first = IntStream.range(0, 1000).mapToObj(number -> add()).toList();
        assertEquals("1000 0 0 too_many", round());
        assertEquals(1000, rows.since.size());

        // It stands before all others in the list.
        bucket.addFirst(rows.now, OLD);
        rows.now = rows.now.plus(Duration.ofDays(1));
        assertEquals("1001 0 1 too_many", round());
        assertTrue(rows.since.keySet().containsAll(first));
        assertTrue(rows.since.values().stream().allMatch(MemoryGarbageRows.NOW::equals));

        rows.names.add(first.getFirst());
        assertEquals("1000 0 0 too_many", round());
        assertEquals(1000, rows.since.size());
    }

    private ObjectName add() {
        return bucket.add(MemoryGarbageRows.NOW, OLD);
    }

    /** One count each day. */
    private void days(int number) {
        for (int day = 0; day < number; day++) {
            rows.now = rows.now.plus(Duration.ofDays(1));
            round();
        }
    }

    /** The numbers "withoutRow due leftOut" of the first line, and its code. */
    private String round() {
        List<JsonObject> lines = LogLines.of(() -> assertTrue(files.countAndDelete(() -> true)));
        JsonObject line = lines.getFirst();
        String numbers =
                "%s %s %s"
                        .formatted(
                                line.getInteger("withoutRow"),
                                line.getInteger("due"),
                                line.getInteger("leftOut"));
        String code = line.getString("failureCode");
        return code == null ? numbers : numbers + " " + code;
    }
}
