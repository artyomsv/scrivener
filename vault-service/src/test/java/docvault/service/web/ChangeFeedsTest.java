package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.ChangeKind;
import docvault.service.db.RecordChange;
import docvault.service.web.ChangeFeeds.Answer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The feeds without a server. ChangesCallTest asks the running service. */
@Covers("NFR-14")
class ChangeFeedsTest {

    private static final String A = "TEST-a";
    private static final String B = "TEST-b";

    private final TestClock clock = new TestClock();
    private final ChangeFeeds feeds = new ChangeFeeds(clock);

    @Test
    void theFirstAnswerSaysReadAllAndTheNextOneOnlyWhatChanged() {
        Answer first = feeds.read(A, null);
        assertTrue(first.reset());
        assertEquals(List.of(), first.items());
        RecordChange filing = filing(1);
        RecordChange session = new RecordChange(ChangeKind.VAULT_SESSION, UUID.randomUUID(), null);
        feeds.add(A, List.of(filing, session));
        Answer second = feeds.read(A, first.cursor());
        assertFalse(second.reset());
        assertEquals(List.of(filing, session), second.items());
        assertEquals(second, feeds.read(A, first.cursor()), "a lost answer can be asked again");
        assertEquals(new Answer(second.cursor(), false, List.of()), feeds.read(A, second.cursor()));
    }

    /** The newest version wins, also when two commits come in the other order. */
    @Test
    void severalChangesOfOneRecordAreOneItem() {
        String cursor = feeds.read(A, null).cursor();
        UUID id = UUID.randomUUID();
        RecordChange other = filing(1);
        feeds.add(A, List.of(new RecordChange(ChangeKind.FILING, id, 1), other));
        feeds.add(A, List.of(new RecordChange(ChangeKind.FILING, id, 3)));
        feeds.add(A, List.of(new RecordChange(ChangeKind.FILING, id, 2)));
        assertEquals(
                List.of(other, new RecordChange(ChangeKind.FILING, id, 3)),
                feeds.read(A, cursor).items());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "0", "-", "TEST", "00000000-0000-4000-8000-000000000000-0"})
    void anUnknownCursorSaysReadAll(String cursor) {
        String known = feeds.read(A, null).cursor();
        feeds.add(A, List.of(filing(1)));
        assertReset(A, cursor);
        assertReset(A, known + "0".repeat(18));
        assertReset(A, known.replaceAll("[0-9]+$", "2"));
        assertEquals(1, feeds.read(A, known).items().size());
    }

    /** A new object is what a restart of the service makes. */
    @Test
    void afterARestartTheOldCursorSaysReadAll() {
        String cursor = feeds.read(A, null).cursor();
        ChangeFeeds restarted = new ChangeFeeds(clock);
        assertTrue(restarted.read(A, cursor).reset());
        restarted.add(A, List.of(filing(1)));
        Answer answer = restarted.read(A, cursor);
        assertTrue(answer.reset());
        assertEquals(List.of(), answer.items());
    }

    @Test
    void anotherUserSeesNothingAndCannotCount() {
        String ofA = feeds.read(A, null).cursor();
        String ofB = feeds.read(B, null).cursor();
        feeds.add(A, List.of(filing(1), filing(1)));
        assertEquals(new Answer(ofB, false, List.of()), feeds.read(B, ofB));
        assertReset(B, ofA);
        assertReset(B, feeds.read(A, ofA).cursor());
        assertEquals(ofB, feeds.read(B, null).cursor());
    }

    @Test
    void aCursorBeforeAForgottenRecordSaysReadAll() {
        String old = feeds.read(A, null).cursor();
        feeds.add(A, List.of(filing(1)));
        String next = feeds.read(A, old).cursor();
        feeds.add(A, filings(ChangeFeed.MOST_ITEMS - 1));
        assertEquals(ChangeFeed.MOST_ITEMS, feeds.read(A, old).items().size());
        feeds.add(A, List.of(filing(1)));
        assertReset(A, old);
        Answer answer = feeds.read(A, next);
        assertFalse(answer.reset());
        assertEquals(ChangeFeed.MOST_ITEMS, answer.items().size());
    }

    @Test
    void manyChangesOfOneRecordForgetNoOther() {
        String cursor = feeds.read(A, null).cursor();
        RecordChange other = filing(1);
        feeds.add(A, List.of(other));
        UUID id = UUID.randomUUID();
        for (int version = 1; version <= 2 * ChangeFeed.MOST_ITEMS; version++) {
            feeds.add(A, List.of(new RecordChange(ChangeKind.FILING, id, version)));
        }
        assertEquals(
                List.of(other, new RecordChange(ChangeKind.FILING, id, 2 * ChangeFeed.MOST_ITEMS)),
                feeds.read(A, cursor).items());
    }

    /** Nobody knows if the last commit worked. */
    @Test
    void afterALostChangeTheCursorSaysReadAll() {
        String ofA = feeds.read(A, null).cursor();
        String ofB = feeds.read(B, null).cursor();
        feeds.lose(A);
        assertReset(A, ofA);
        assertFalse(feeds.read(B, ofB).reset());
    }

    /** New changes do not keep a feed that nobody reads. */
    @Test
    void aFeedThatNobodyReadsGoesAway() {
        String ofA = feeds.read(A, null).cursor();
        clock.skip(ChangeFeeds.KEPT.minus(Duration.ofMinutes(1)));
        String ofB = feeds.read(B, null).cursor();
        feeds.add(A, List.of(filing(1)));
        assertEquals(2, feeds.users());
        clock.skip(Duration.ofMinutes(1));
        feeds.add(B, List.of(filing(1)));
        assertEquals(1, feeds.users());
        assertEquals(1, feeds.items());
        assertEquals(1, feeds.read(B, ofB).items().size());
        assertReset(A, ofA);
    }

    @Test
    void withoutAReaderNothingIsKept() {
        feeds.add(A, List.of(filing(1)));
        assertEquals(0, feeds.users());
    }

    @Test
    void theFeedThatNobodyReadForTheLongestTimeMakesRoom() {
        String ofA = feeds.read(A, null).cursor();
        String ofB = feeds.read(B, null).cursor();
        for (int user = 2; user < ChangeFeeds.MOST_USERS; user++) {
            feeds.read("TEST-" + user, null);
        }
        assertFalse(feeds.read(A, ofA).reset());
        feeds.read("TEST-one-more", null);
        assertEquals(ChangeFeeds.MOST_USERS, feeds.users());
        assertFalse(feeds.read(A, ofA).reset());
        assertReset(B, ofB);
    }

    /** Another user can fill the memory, but the small feed of A stays whole. */
    @Test
    void theBiggestFeedPaysWhenTheMemoryIsFull() {
        String ofA = feeds.read(A, null).cursor();
        feeds.add(A, List.of(filing(1)));
        int full = ChangeFeeds.MOST_ITEMS / ChangeFeed.MOST_ITEMS;
        List<String> cursors = new ArrayList<>();
        for (int user = 0; user < full; user++) {
            cursors.add(feeds.read("TEST-" + user, null).cursor());
            feeds.add("TEST-" + user, filings(ChangeFeed.MOST_ITEMS));
        }
        assertEquals(ChangeFeeds.MOST_ITEMS, feeds.items());
        assertEquals(1, feeds.read(A, ofA).items().size());
        int resets = 0;
        for (int user = 0; user < full; user++) {
            resets += feeds.read("TEST-" + user, cursors.get(user)).reset() ? 1 : 0;
        }
        assertEquals(1, resets, "one record too much, so one feed lost its oldest one");
    }

    /** A reader that always goes on from its last cursor gets each change. */
    @Test
    void manyThreadsLoseNothingBetweenTwoCursors() throws Exception {
        int writers = 4;
        int each = ChangeFeed.MOST_ITEMS / writers;
        String cursor = feeds.read(A, null).cursor();
        Set<UUID> written = new HashSet<>();
        Set<UUID> seen = new HashSet<>();
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(writers)) {
            List<Future<?>> running = new ArrayList<>();
            for (int writer = 0; writer < writers; writer++) {
                List<RecordChange> changes = filings(each);
                changes.forEach(change -> written.add(change.id()));
                running.add(
                        threads.submit(() -> {
                            start.await();
                            for (RecordChange change : changes) {
                                feeds.add(A, List.of(change));
                            }
                            return true;
                        }));
            }
            start.countDown();
            boolean isLast = false;
            while (!isLast) {
                // Asked before the read, so the last read comes after all changes.
                isLast = running.stream().allMatch(Future::isDone);
                Answer answer = feeds.read(A, cursor);
                assertFalse(answer.reset());
                answer.items().forEach(change -> assertTrue(seen.add(change.id()), "seen twice"));
                cursor = answer.cursor();
            }
            for (Future<?> writer : running) {
                writer.get();
            }
        }
        assertEquals(written, seen);
    }

    private void assertReset(String user, String cursor) {
        Answer answer = feeds.read(user, cursor);
        assertTrue(answer.reset());
        assertEquals(List.of(), answer.items());
        assertNotEquals(cursor, answer.cursor());
    }

    private static RecordChange filing(int version) {
        return new RecordChange(ChangeKind.FILING, UUID.randomUUID(), version);
    }

    private static List<RecordChange> filings(int count) {
        List<RecordChange> changes = new ArrayList<>();
        for (int number = 0; number < count; number++) {
            changes.add(filing(1));
        }
        return changes;
    }
}
