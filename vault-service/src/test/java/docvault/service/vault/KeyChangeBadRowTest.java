package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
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
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Rows that no key opens, and when a key change stops (docs/spec/01, section 16.1). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "NFR-08"})
class KeyChangeBadRowTest {

    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;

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

    /** Rows of the old epoch: a label, a return and three years. */
    @BeforeEach
    void changeTheKeyOfAVaultWithRecords() throws Exception {
        user = users.open();
        users.users.connection.asUser(user.sub, TestPeriods::addFiling);
        users.users.connection.asUser(user.sub, TestPeriods::add);
        users.users.connection.asUser(user.sub, TestPeriods::add);
        users.replaceTheCodeWithALabel(user);
    }

    @AfterEach
    void closeTheVaults() {
        KeyChangeUsers.switchOn();
        TestPlaces.free(vaults);
    }

    /** One of each kind can be a broken disk. A fault in our code would hit more of one kind. */
    @Test
    void threeBadRowsOfThreeKindsDoNotStopTheChange() {
        TestKeyChange.breakRow(user, "period", 1);
        TestKeyChange.breakRow(user, "filing", 0);
        TestKeyChange.breakRow(user, "unlock_method", 0);
        int alarms = accessAlarms();

        List<JsonObject> lines = work.finish(user);

        assertEquals(
                List.of("old_row_unreadable", "old_row_unreadable", "old_row_unreadable"),
                TestKeyChange.codesOf("security_alarm", lines));
        assertEquals(List.of("filing", "period", "unlock_method"), typesOf(lines));
        assertEquals(List.of("DONE 2 of 5"), TestKeyChange.state(user));
        assertEquals(0, TestKeyChange.oldKeys(user));
        assertTrue(accessAlarms() > alarms);
        assertEquals("KEY_CHANGE_DONE", user.accessLog().getLast());
    }

    private static List<String> typesOf(List<JsonObject> lines) {
        return lines.stream()
                .filter(line -> line.containsKey("dataKeyId"))
                .map(line -> line.getString("recordType"))
                .sorted()
                .toList();
    }

    private int accessAlarms() {
        return Collections.frequency(user.accessLog(), "SECURITY_ALARM");
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void twoBadRowsOfOneKindStopTheChangeUntilARepair(int epoch) throws Exception {
        for (int row = 0; row < 2; row++) {
            TestKeyChange.breakRow(user, "period", row);
            TestKeyChange.setEpoch(user, "period", row, epoch);
        }

        assertStops("too_many_bad_rows", work.finish(user));

        for (int row = 0; row < 2; row++) {
            TestKeyChange.breakRow(user, "period", row);
            TestKeyChange.setEpoch(user, "period", row, 1);
        }
        openAgain();
        work.finish(user);
        assertEquals(List.of("DONE 5 of 5"), TestKeyChange.state(user));
        assertEquals(6, work.openKeys(user).size());
    }

    private void assertStops(String reason, List<JsonObject> lines) {
        assertEquals(List.of(reason), TestKeyChange.codesOf("key_change_stopped", lines));
        assertEquals(
                "key_change_stopped", TestKeyChange.codesOf("security_alarm", lines).getLast());
        assertEquals("SECURITY_ALARM", user.accessLog().getLast());
        assertEquals(1, TestKeyChange.oldKeys(user));
        String state = TestKeyChange.state(user).getFirst();
        assertTrue(state.endsWith(" stopped"), state);
        assertFalse(state.contains("with a place"), state);
    }

    private void openAgain() throws Exception {
        TestPlaces.free(vaults);
        KeyChangeUsers.method(user, PAPER);
        assertTrue(work.isOpen(user));
    }

    /** With no good row, the old key itself is in doubt. */
    @Test
    void aBadRowBesideNoGoodOneStopsTheChange() {
        users.users.connection.asUser(
                user.sub,
                tx ->
                        tx.update(
                                "DELETE FROM vault.data_key WHERE record_type"
                                        + " NOT IN ('vault', 'filing')",
                                Binder.NONE));
        TestKeyChange.breakRow(user, "filing", 0);

        assertStops("too_many_bad_rows", work.finish(user));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void aRowOfANewerBuildStopsTheChangeUntilARepair(int epoch) throws Exception {
        TestKeyChange.setFormat(user, "period", 1, 2);
        TestKeyChange.setEpoch(user, "period", 1, epoch);

        List<JsonObject> lines = work.finish(user);

        assertStops("unknown_format", lines);
        assertEquals(List.of("period"), typesOf(lines));
        TestKeyChange.setFormat(user, "period", 1, 1);
        TestKeyChange.setEpoch(user, "period", 1, 1);
        openAgain();
        work.finish(user);
        assertEquals(List.of("DONE 5 of 5"), TestKeyChange.state(user));
    }

    /** Else its record would be lost together with the old key. */
    @Test
    void aRowWithARaisedEpochIsSaved() {
        TestKeyChange.setEpoch(user, "period", 1, 2);

        List<JsonObject> lines = work.finish(user);

        assertEquals(List.of("old_row_unreadable"), TestKeyChange.codesOf("security_alarm", lines));
        assertEquals(List.of("DONE 5 of 5"), TestKeyChange.state(user));
        assertEquals(6, work.openKeys(user).size());
    }

    /** The second run must find the first bad row again. With one bad row only, it would end. */
    @Test
    void aLockAfterABadRowDoesNotForgetIt() throws Exception {
        for (int row = 0; row < 2; row++) {
            TestKeyChange.breakRow(user, "period", row);
            TestKeyChange.setEpoch(user, "period", row, 2);
        }
        int alarms = accessAlarms();
        KeyChangeRun worker = work.worker(1);
        for (int step = 0; accessAlarms() == alarms; step++) {
            assertTrue(step < 50, "no alarm comes");
            TestKeyChange.step(worker, user);
        }
        TestKeyChange.step(worker, user);
        assertEquals(1, TestKeyChange.oldKeys(user));

        openAgain();
        assertStops("too_many_bad_rows", work.finish(user));
    }

    /** It is perhaps the key in memory that is wrong. Each row would get it. */
    @Test
    void aMethodListThatDoesNotFitStopsTheChangeAndClosesTheVault() throws Exception {
        user.change("UPDATE vault.vault SET method_list_check = decode(repeat('00', 32), 'hex')");
        List<String> before = user.texts("SELECT md5(k::text) FROM vault.data_key k ORDER BY id");

        assertStops("method_list_damaged", work.finish(user));

        assertEquals(before, user.texts("SELECT md5(k::text) FROM vault.data_key k ORDER BY id"));
        for (int wait = 0; work.isOpen(user); wait++) {
            assertTrue(wait < 500, "the vault is still open");
            Thread.sleep(20);
        }
    }

    /**
     * The last stop is older than a day, so the begin gives the alarm. The stop that follows is the
     * same fact. Both rows are in one step, so they are one line in the access log.
     */
    @Test
    void aLateChangeThatStopsAgainIsOneAlarmForEachUnlock() throws Exception {
        user.change(
                """
                UPDATE vault.key_change
                   SET started_at = now() - interval '50 hours',
                       stopped_at = now() - interval '25 hours'
                """);
        TestKeyChange.breakRow(user, "period", 0);
        TestKeyChange.breakRow(user, "period", 1);
        int alarms = accessAlarms();

        assertOneAlarmOfTheStop(work.finish(user));
        assertEquals(alarms + 2, accessAlarms(), "one of the stop and one of the rows");

        openAgain();
        assertOneAlarmOfTheStop(work.finish(user));
    }

    private static void assertOneAlarmOfTheStop(List<JsonObject> lines) {
        assertEquals(
                List.of("too_many_bad_rows"), TestKeyChange.codesOf("key_change_stopped", lines));
        List<String> alarms = TestKeyChange.codesOf("security_alarm", lines);
        assertEquals(1, Collections.frequency(alarms, "key_change_stopped"), alarms::toString);
    }

    /** Only the user can write it again, and for this the vault must be open. */
    @Test
    void aDamagedNameOfTheVaultStopsTheChangeAndTheVaultStaysOpen() {
        TestKeyChange.breakRow(user, "vault", 0);

        assertStops("vault_content_damaged", work.finish(user));

        assertTrue(work.isOpen(user));
    }

    /** The bad rows were tried with the key in memory. The stored one could still open them. */
    @Test
    void anotherStoredOldKeyIsNotDeleted() {
        user.change("DELETE FROM vault.old_vault_key");
        user.change(
                """
                INSERT INTO vault.old_vault_key (vault_id, old_epoch, new_epoch, locked_key)
                SELECT id, 1, 2, decode('01' || repeat('00', 60), 'hex') FROM vault.vault
                """);

        assertStops("old_key_differs", work.finish(user));
    }

    /** The page and the operator hear it once for each opening. */
    @Test
    void aChangeOlderThanADayIsAnAlarmAndGoesOn() {
        user.change("UPDATE vault.key_change SET started_at = now() - interval '25 hours'");

        List<JsonObject> lines = work.finish(user);

        assertEquals(List.of("key_change_stopped"), TestKeyChange.codesOf("security_alarm", lines));
        assertEquals(List.of(), TestKeyChange.codesOf("key_change_stopped", lines));
        assertEquals(List.of("DONE 5 of 5"), TestKeyChange.state(user));
    }
}
