package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.document.TestUploads.Rows;
import docvault.service.storage.DeleteListFile;
import docvault.service.storage.OldFiles;
import docvault.service.storage.StoreFault;
import docvault.service.storage.dao.ObjectPurgeDao;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** What the daily work deletes and what stays (docs/spec/02, sections 12.3 and 14.4). */
@Covers({"NFR-55", "NFR-58"})
class ObjectPurgeTest {

    private static final String LOCKED_COLUMNS =
            """
            SELECT count(*) || ' ' || count(*) FILTER
                     (WHERE has_column_privilege(current_user, c.oid, a.attnum, 'SELECT'))
              FROM pg_class c
              JOIN pg_namespace n ON n.oid = c.relnamespace
              JOIN pg_attribute a ON a.attrelid = c.oid
             WHERE n.nspname IN ('vault', 'session') AND c.relkind = 'r'
               AND a.attname LIKE 'locked\\_%'
            """;

    private final TestPurge test = new TestPurge();

    @AfterEach
    void close() {
        test.close();
    }

    /** The bucket cannot be listed at the start. The next day would be late. */
    @Test
    void aRoundWithoutACountComesAgainSoon() {
        ObjectPurge purge =
                new ObjectPurge(
                        test.sql(),
                        new OldFiles(new ObjectPurgeDao()),
                        () -> test.store,
                        () -> test.list,
                        TestPurge.AGES,
                        mayWork -> false,
                        () -> true);

        assertEquals(ObjectPurge.PAUSE_AFTER_A_FAULT, purge.round());
    }

    /** The same row stays one minute before the limit and goes one minute after it. */
    @Test
    void aBrokenWriteIsGoneAfterOneHour() {
        String user = test.users.add();
        Rows write = test.unfinished(user, 59);
        Rows complete = test.stored(user);
        TestPurge.passMinutes(complete.upload().value(), 120);

        assertEquals(ObjectPurge.DAY, test.purge().round());
        assertEquals(List.of("WRITING"), test.state(user, write));
        assertTrue(test.isInStorage(write));

        TestPurge.passMinutes(write.upload().value(), 2);
        assertEquals(ObjectPurge.DAY, test.purge().round());
        assertEquals(List.of(), test.state(user, write));
        assertFalse(test.isInStorage(write));
        assertEquals(List.of("STORED"), test.state(user, complete));
        assertTrue(test.isInStorage(complete));
    }

    @Test
    void aFileForALaterTimeStaysUntilThen() {
        String user = test.users.add();
        Rows later = test.marked(user, 35 * 24 * 60);

        test.purge().round();
        assertEquals(List.of("DELETE_PENDING"), test.state(user, later));
        assertTrue(test.isInStorage(later));

        TestPurge.passMinutes(later.upload().value(), 35 * 24 * 60 + 1);
        test.purge().round();
        assertEquals(List.of(), test.state(user, later));
        assertFalse(test.isInStorage(later));
    }

    /** The files of all users go in one round, and no vault is open. */
    @Test
    void theRowGoesAfterItsFile() {
        String one = test.users.add();
        String two = test.users.add();
        Rows first = test.marked(one, 0);
        Rows second = test.marked(two, 0);
        AtomicInteger seen = new AtomicInteger();
        test.store.afterDelete =
                name -> {
                    Rows file = name.equals(first.name()) ? first : second;
                    String user = name.equals(first.name()) ? one : two;
                    assertEquals(List.of("DELETE_PENDING"), test.state(user, file));
                    seen.incrementAndGet();
                };

        test.purge().round();

        assertEquals(2, seen.get());
        assertEquals(List.of(), test.state(one, first));
        assertEquals(List.of(), test.state(two, second));
        assertTrue(test.store.files.isEmpty());
    }

    @Test
    void whileS3IsAwayTheRowsStayAndTheNextRoundFinishes() {
        String user = test.users.add();
        Rows marked = test.marked(user, 0);
        Rows write = test.unfinished(user, 61);
        test.store.fault = Optional.of(StoreFault.UNREACHABLE);

        assertEquals(ObjectPurge.PAUSE_AFTER_A_FAULT, test.purge().round());
        assertEquals(List.of("DELETE_PENDING"), test.state(user, marked));
        assertEquals(List.of("DELETE_PENDING"), test.state(user, write));
        assertEquals(2, test.store.files.size());

        test.store.fault = Optional.empty();
        assertEquals(ObjectPurge.DAY, test.purge().round());
        assertEquals(List.of(), test.state(user, marked));
        assertEquals(List.of(), test.state(user, write));
        assertTrue(test.store.files.isEmpty());
    }

    @Test
    void oneFileWithAFaultDoesNotStopTheOthers() {
        String user = test.users.add();
        List<Rows> good = List.of(test.marked(user, 0), test.marked(user, 0));
        Rows broken = test.marked(user, 0);
        test.store.broken = Optional.of(broken.name());

        assertEquals(ObjectPurge.PAUSE_AFTER_A_FAULT, test.purge().round());

        good.forEach(file -> assertEquals(List.of(), test.state(user, file)));
        assertEquals(List.of("DELETE_PENDING"), test.state(user, broken));
        assertEquals(Set.of(broken.name()), test.store.files.keySet());
    }

    @Test
    void oldFilesOfTheDeleteListGoAndTheOthersStay() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        DeleteListFile young = add(today.minusDays(39));
        DeleteListFile newest = add(today);
        for (int number = 0; number <= ObjectPurge.PART; number++) {
            add(today.minusDays(42));
        }

        assertEquals(ObjectPurge.DAY, test.purge().round());

        assertEquals(Set.of(young, newest), test.list.files);
    }

    /** The two buckets have own rights. */
    @Test
    void aFaultOfOneBucketDoesNotStopTheOther() {
        String user = test.users.add();
        Rows marked = test.marked(user, 0);
        add(LocalDate.EPOCH);
        test.store.fault = Optional.of(StoreFault.ACCESS_DENIED);
        assertEquals(ObjectPurge.PAUSE_AFTER_A_FAULT, test.purge().round());
        assertEquals(Set.of(), test.list.files);

        add(LocalDate.EPOCH);
        test.store.fault = Optional.empty();
        test.list.fault = Optional.of(StoreFault.ACCESS_DENIED);
        assertEquals(ObjectPurge.PAUSE_AFTER_A_FAULT, test.purge().round());
        assertEquals(List.of(), test.state(user, marked));
        assertEquals(1, test.list.files.size());
    }

    /** An entry of the first day is still needed in its last second, so one more day must end. */
    @Test
    void theLimitCountsWholeDaysAndIsNeverShorterThanTheBackups() {
        LocalDate today = LocalDate.EPOCH.plusDays(100);

        assertEquals(
                LocalDate.EPOCH.plusDays(60), ObjectPurge.firstKept(today, Duration.ofDays(40)));
        assertEquals(
                LocalDate.EPOCH.plusDays(65), ObjectPurge.firstKept(today, Duration.ofDays(1)));
    }

    /** WorkerRightsTest compares each right of the role with the specification. */
    @Test
    void theWorkerReadsNoLockedColumn() {
        String all =
                test.users.asWorker(tx ->
                        tx.one(LOCKED_COLUMNS, statement -> {}, row -> row.getString(1))
                                .orElseThrow());

        assertTrue(all.matches("[1-9][0-9]* 0"), all);
    }

    private DeleteListFile add(LocalDate day) {
        DeleteListFile file = new DeleteListFile(day, UUID.randomUUID());
        test.list.add(file.day(), file.name(), new byte[1]);
        return file;
    }
}
