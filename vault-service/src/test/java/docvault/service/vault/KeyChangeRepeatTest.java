package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.ForeignChange;
import docvault.service.db.PoolSettings;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.period.TestPeriods;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * What the work of a key change reads again, and what it takes over from the work before a lock
 * (docs/spec/01, section 16.1). Each step reads one row, so each place is between two rows.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "NFR-08"})
class KeyChangeRepeatTest {

    /** The begin, one step for each row, and one that finds no row. */
    private static final int STEPS_BEFORE_THE_ROUND = 7;

    /** The five rows and the one of the content of the vault. */
    private static final int ALL_ROWS = 6;

    private static final String OLD_ROW =
            "SELECT id || ' ' || encode(locked_key, 'hex') FROM vault.data_key"
                    + " WHERE record_type = 'period' ORDER BY id LIMIT 1";

    private static KeyChangeUsers users;

    @Inject OpenVaults vaults;
    @Inject TestKeyChange work;

    private User user;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new KeyChangeUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    /** Five rows of the old epoch: four years and a label. */
    @BeforeEach
    void changeTheKeyOfAVaultWithRecords() throws Exception {
        user = users.open();
        for (int year = 0; year < 4; year++) {
            users.users.connection.asUser(user.sub, TestPeriods::add);
        }
        users.replaceTheCodeWithALabel(user);
    }

    @AfterEach
    void closeTheVaults() {
        KeyChangeUsers.switchOn();
        TestPlaces.free(vaults);
    }

    private static void steps(KeyChangeRun worker, User user, int number) {
        for (int step = 0; step < number; step++) {
            TestKeyChange.step(worker, user);
        }
    }

    private void lockAndOpenAgain() throws Exception {
        TestPlaces.free(vaults);
        KeyChangeUsers.method(user, MethodKind.RECOVERY_KEY);
        assertTrue(work.isOpen(user));
    }

    /** At least three rows come before it, each in its own step. */
    @Test
    void aRaisedRowOfALaterStepIsSavedToo() {
        Map<UUID, String> before = work.openKeys(user);
        TestKeyChange.setEpoch(user, "period", 3, 2);

        List<JsonObject> lines = TestKeyChange.finish(work.worker(1), user);

        assertEquals(List.of("old_row_unreadable"), TestKeyChange.codesOf("security_alarm", lines));
        assertEquals(List.of("DONE 5 of 5"), TestKeyChange.state(user));
        assertEquals(before, work.openKeys(user));
    }

    /** Somebody puts a row back as it was. The batches have passed its place. */
    @Test
    void aRowOfTheOldEpochThatComesBehindTheBatchesIsNotLost() throws Exception {
        Map<UUID, String> before = work.openKeys(user);
        String[] old = user.texts(OLD_ROW).getFirst().split(" ", 2);
        KeyChangeRun worker = work.worker(1);
        steps(worker, user, STEPS_BEFORE_THE_ROUND);
        ForeignChange.make(
                """
                UPDATE vault.data_key SET epoch = 1, locked_key = decode('%s', 'hex')
                 WHERE id = '%s'
                """
                        .formatted(old[1], old[0]));

        TestKeyChange.finish(worker, user);

        assertEquals(List.of("DONE 6 of 5"), TestKeyChange.state(user));
        assertEquals(0, TestKeyChange.oldKeys(user));
        assertEquals(before, work.openKeys(user));
    }

    /** The batches have read this row already, and the round before the end reads only epoch 2. */
    @ParameterizedTest
    @ValueSource(ints = {0, 3})
    void aRowWithAForeignEpochJustBeforeTheEndIsNotLost(int epoch) throws Exception {
        Map<UUID, String> before = work.openKeys(user);
        String[] old = user.texts(OLD_ROW).getFirst().split(" ", 2);
        KeyChangeRun worker = work.worker(1);
        steps(worker, user, STEPS_BEFORE_THE_ROUND + ALL_ROWS + 1);
        assertEquals(1, TestKeyChange.oldKeys(user));
        ForeignChange.make(
                """
                UPDATE vault.data_key SET epoch = %d, locked_key = decode('%s', 'hex')
                 WHERE id = '%s'
                """
                        .formatted(epoch, old[1], old[0]));

        List<JsonObject> lines = TestKeyChange.finish(worker, user);

        assertEquals(List.of("old_row_unreadable"), TestKeyChange.codesOf("security_alarm", lines));
        assertEquals(List.of("DONE 6 of 5"), TestKeyChange.state(user));
        assertEquals(before, work.openKeys(user));
    }

    /** Good rows come behind it. The place of the test must stay before it all the same. */
    @Test
    void aBadRowIsFoundAgainAfterALock() throws Exception {
        TestKeyChange.breakRow(user, "period", 0);
        TestKeyChange.setEpoch(user, "period", 0, 2);
        KeyChangeRun worker = work.worker(1);
        List<JsonObject> first =
                LogLines.of(() -> steps(worker, user, STEPS_BEFORE_THE_ROUND + ALL_ROWS + 1));
        assertEquals(List.of("old_row_unreadable"), TestKeyChange.codesOf("security_alarm", first));
        assertEquals(1, TestKeyChange.oldKeys(user));
        lockAndOpenAgain();

        List<JsonObject> second = TestKeyChange.finish(work.worker(1), user);

        assertEquals(
                List.of("old_row_unreadable"), TestKeyChange.codesOf("security_alarm", second));
        assertEquals(List.of("DONE 4 of 5"), TestKeyChange.state(user));
    }

    /** It is lost with the old key, so its alarm must be there before. */
    @Test
    void aRowThatBreaksJustBeforeTheEndHasAnAlarm() {
        KeyChangeRun worker = work.worker(1);
        steps(worker, user, STEPS_BEFORE_THE_ROUND + ALL_ROWS + 1);
        TestKeyChange.breakRow(user, "period", 1);
        TestKeyChange.setEpoch(user, "period", 1, 1);

        List<JsonObject> lines = TestKeyChange.finish(worker, user);

        assertEquals(List.of("old_row_unreadable"), TestKeyChange.codesOf("security_alarm", lines));
        assertEquals(List.of("DONE 5 of 5"), TestKeyChange.state(user));
    }

    /** The same worker sees the vault again. Nothing that it knew before the lock counts. */
    @Test
    void eachOpeningBeginsWithAnEmptyMemory() throws Exception {
        user.change("UPDATE vault.key_change SET started_at = now() - interval '25 hours'");
        KeyChangeRun worker = work.worker(1);
        List<JsonObject> first = LogLines.of(() -> steps(worker, user, 2));
        assertEquals(List.of("key_change_stopped"), TestKeyChange.codesOf("security_alarm", first));
        lockAndOpenAgain();

        List<JsonObject> second = TestKeyChange.finish(worker, user);

        assertEquals(
                List.of("key_change_stopped"), TestKeyChange.codesOf("security_alarm", second));
        assertEquals(List.of("DONE 5 of 5"), TestKeyChange.state(user));
    }

    /** Else a vault that is open only for a short time never comes to the end. */
    @Test
    void theTestOfTheRowsGoesOnAfterALock() throws Exception {
        int tested = 3;
        steps(work.worker(1), user, STEPS_BEFORE_THE_ROUND + tested);
        assertEquals(List.of("RELOCKING 5 of 5 with a place"), TestKeyChange.state(user));
        lockAndOpenAgain();

        List<JsonObject> lines = TestKeyChange.finish(work.worker(1), user);

        long read = lines.stream().filter(line -> "round".equals(line.getString("step"))).count();
        assertEquals(ALL_ROWS - tested, read);
        assertEquals(List.of("DONE 5 of 5"), TestKeyChange.state(user));
    }

    private static int triesUntil(long end, KeyChangeRun worker) throws InterruptedException {
        int number = 0;
        while (System.nanoTime() < end) {
            worker.next();
            number++;
        }
        return number;
    }

    /** A vault that cannot work now comes back after a pause, and not at once. */
    @Test
    void aBusyVaultIsNotTriedWithoutAPause() {
        KeyChangeRun worker = work.worker(1);
        worker.add(user.vault().id());
        long end = System.nanoTime() + Duration.ofSeconds(1).toNanos();

        int tries =
                TestPlaces.duringAChange(
                        vaults,
                        user.vault().id(),
                        () ->
                                assertTimeoutPreemptively(
                                        Duration.ofSeconds(10), () -> triesUntil(end, worker)));

        assertTrue(tries > 0 && tries <= 12, "so many tries in one second: " + tries);
        assertEquals(List.of("KEY_CHANGED 0 of 5"), TestKeyChange.state(user));
    }
}
