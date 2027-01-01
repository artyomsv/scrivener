package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.ForeignChange;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.period.TestPeriods;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Somebody with rights in the database changes the epoch of data keys to one that the running key
 * change does not know. The old vault key may not go before these rows were tried too
 * (docs/spec/01, section 16.1). The change goes from epoch 1 to 2.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "NFR-08"})
class KeyChangeForeignEpochTest {

    private static final String ALARM = "old_row_unreadable";

    /** The five rows of the old epoch. */
    private static final List<String> FIVE_ALARMS = Collections.nCopies(5, ALARM);

    private static final String PERIODS =
            """
            SELECT id::text FROM vault.data_key
             WHERE record_type = 'period' AND epoch = %d ORDER BY id
            """;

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

    /** Rows of the old epoch: a label and four years. */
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

    @ParameterizedTest
    @ValueSource(ints = {0, 3})
    void oneRowIsSaved(int epoch) {
        Map<UUID, String> before = work.openKeys(user);
        TestKeyChange.setEpoch(user, "period", 1, epoch);

        List<JsonObject> lines = work.finish(user);

        assertEquals(List.of(ALARM), TestKeyChange.codesOf("security_alarm", lines));
        assertEverythingIsSaved(before);
    }

    private void assertEverythingIsSaved(Map<UUID, String> before) {
        assertEquals(List.of("DONE 5 of 5"), TestKeyChange.state(user));
        assertEquals(0, TestKeyChange.oldKeys(user));
        assertEquals(6, before.size());
        assertEquals(before, work.openKeys(user));
    }

    /** No row of the old epoch is left then, and each other row is good. */
    @ParameterizedTest
    @ValueSource(ints = {0, 3})
    void allRowsAreSaved(int epoch) {
        Map<UUID, String> before = work.openKeys(user);
        for (int year = 0; year < 4; year++) {
            TestKeyChange.setEpoch(user, "period", year, epoch);
        }
        TestKeyChange.setEpoch(user, "unlock_method", 0, epoch);

        List<JsonObject> lines = work.finish(user);

        assertEquals(FIVE_ALARMS, TestKeyChange.codesOf("security_alarm", lines));
        assertEverythingIsSaved(before);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 3})
    void twoBadRowsStopTheChange(int epoch) {
        for (int year = 0; year < 2; year++) {
            TestKeyChange.breakRow(user, "period", year);
            TestKeyChange.setEpoch(user, "period", year, epoch);
        }

        assertStops(work.finish(user));
    }

    private void assertStops(List<JsonObject> lines) {
        assertEquals(
                List.of("too_many_bad_rows"), TestKeyChange.codesOf("key_change_stopped", lines));
        assertEquals(1, TestKeyChange.oldKeys(user));
    }

    /** One bad row may stay. Each later unlock says it, also when its epoch is too high. */
    @ParameterizedTest
    @ValueSource(ints = {0, 3})
    void aBadRowThatStaysIsAnAlarmAtTheNextUnlock(int epoch) throws Exception {
        TestKeyChange.breakRow(user, "period", 1);
        TestKeyChange.setEpoch(user, "period", 1, epoch);

        List<JsonObject> lines = work.finish(user);

        assertEquals(List.of(ALARM), TestKeyChange.codesOf("security_alarm", lines));
        assertEquals(List.of("DONE 4 of 5"), TestKeyChange.state(user));
        TestPlaces.free(vaults);
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());
        assertEquals(
                List.of(ALARM),
                KeyChangeUsers.alarmsOf(
                        () -> other.unlock(MethodKind.VAULT_CODE, KeyChangeUsers.NEW_KEY)));
    }

    /** The key of that time is gone. Three rows of one kind would be more than the limit. */
    @Test
    void rowsThatAnEarlierChangeHasLostDoNotStopTheNextOne() throws Exception {
        beginTheNextChangeWithThreeLostRows();

        List<JsonObject> lines = work.finish(user);

        assertEquals(List.of(ALARM, ALARM, ALARM), TestKeyChange.codesOf("security_alarm", lines));
        assertEquals(List.of("DONE 5 of 5", "DONE 2 of 2"), TestKeyChange.state(user));
        assertEquals(0, TestKeyChange.oldKeys(user));
    }

    /** The first change has its real end. Then the vault goes to epoch 3. */
    private void beginTheNextChangeWithThreeLostRows() throws Exception {
        work.finish(user);
        for (int year = 0; year < 3; year++) {
            loseAYear(year);
        }
        users.replaceTheCode(user);
    }

    private void loseAYear(int year) {
        TestKeyChange.breakRow(user, "period", year);
        TestKeyChange.setEpoch(user, "period", year, 1);
    }

    /** Nobody knows which one is new, so none of them may be lost in silence. */
    @Test
    void oneMoreLostRowThanAtTheStartStopsTheChange() throws Exception {
        beginTheNextChangeWithThreeLostRows();
        loseAYear(3);

        assertStops(work.finish(user));
    }

    /**
     * Runbook R11, section 4, as an operator does it: the triggers of the database work, and only
     * the locked key comes from the backup.
     *
     * @param backup the epoch of the vault at the time of the backup
     * @param live the epoch of the bad rows now
     */
    @ParameterizedTest
    @CsvSource({"1, 1", "1, 2", "1, 0", "1, 3", "2, 1", "2, 2", "2, 3"})
    void theRunbookSavesBadRowsFromABackup(int backup, int live) throws Exception {
        Map<UUID, String> before = work.openKeys(user);
        if (backup == 2) {
            doTheBatch();
        }
        List<String> rows = user.texts(PERIODS.formatted(backup)).subList(0, 2);
        List<String> good = rows.stream().map(this::lockedKeyOf).toList();
        for (int year = 0; year < 2; year++) {
            TestKeyChange.breakRow(user, "period", year);
            TestKeyChange.setEpoch(user, "period", year, live);
        }
        assertStops(work.finish(user));

        for (int row = 0; row < 2; row++) {
            ForeignChange.repair(
                    "UPDATE vault.data_key SET locked_key = decode('%s', 'hex') WHERE id = '%s'"
                            .formatted(good.get(row), rows.get(row)));
        }
        TestPlaces.free(vaults);
        KeyChangeUsers.method(user, MethodKind.RECOVERY_KEY);
        work.finish(user);

        assertTrue(TestKeyChange.state(user).getFirst().startsWith("DONE "));
        assertEquals(0, TestKeyChange.oldKeys(user));
        assertEquals(before, work.openKeys(user));
    }

    private String lockedKeyOf(String row) {
        return user.texts(
                        "SELECT encode(locked_key, 'hex') FROM vault.data_key WHERE id = '%s'"
                                .formatted(row))
                .getFirst();
    }

    /** The begin and one batch. */
    private void doTheBatch() {
        KeyChangeRun worker = work.worker(KeyChangeEnd.MOST_ROWS);
        TestKeyChange.step(worker, user);
        TestKeyChange.step(worker, user);
    }

    /** So the runbook says: never copy the epoch. */
    @Test
    void theDatabaseRefusesTheEpochOfTheBackup() {
        String copyOfBoth =
                "UPDATE vault.data_key SET locked_key = locked_key, epoch = epoch WHERE id = '%s'"
                        .formatted(user.texts(PERIODS.formatted(1)).getFirst());

        IllegalStateException fault =
                assertThrows(IllegalStateException.class, () -> ForeignChange.repair(copyOfBoth));

        assertTrue(fault.getMessage().contains("old epoch"), fault::getMessage);
    }
}
