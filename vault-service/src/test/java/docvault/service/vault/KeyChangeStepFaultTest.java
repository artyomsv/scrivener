package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.AppFaults;
import docvault.service.db.AppFaults.LostCommit;
import docvault.service.db.ChangeSink;
import docvault.service.db.PoolSettings;
import docvault.service.db.Pools;
import docvault.service.db.SignedInUser;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.ops.TestCertificate;
import docvault.service.period.TestPeriods;
import docvault.service.session.OpenVault;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.VaultRef;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Faults of the database in the middle of a key change (docs/spec/01, section 16.2). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "FR-17"})
class KeyChangeStepFaultTest {

    /** The change writes more than this. Else the test plants no fault. */
    private static final int LEAST_WRITES = 6;

    private static final int MOST_WRITES = 40;

    private static KeyChangeUsers users;

    @Inject OpenVaults vaults;
    @Inject TestKeyChange work;
    @Inject Sql sql;
    @Inject Pools pools;
    @Inject SignedInUser signedIn;
    @Inject ChangeSink changes;

    private final AppFaults faults = new AppFaults();

    private User user;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new KeyChangeUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    /** Rows of the old epoch: a label and three years. */
    @BeforeEach
    void changeTheKeyOfAVaultWithRecords() throws Exception {
        user = users.open();
        for (int year = 0; year < 3; year++) {
            users.users.connection.asUser(user.sub, TestPeriods::add);
        }
        users.replaceTheCodeWithALabel(user);
        QuarkusMock.installMockForInstance(faults.sql(pools, signedIn, changes), sql);
    }

    @AfterEach
    void closeTheVaults() {
        KeyChangeUsers.switchOn();
        TestPlaces.free(vaults);
    }

    /** Each write of the whole work fails once, each time for another vault. */
    @Test
    void aFaultAtEachWriteLosesNothing() throws Exception {
        int writes = 0;
        boolean isWhole = false;
        while (!isWhole) {
            assertTrue(writes < MOST_WRITES, "the key change never works");
            User one = users.open();
            users.users.connection.asUser(one.sub, TestPeriods::add);
            users.replaceTheCodeWithALabel(one);
            Map<UUID, String> before = work.openKeys(one);
            KeyChangeRun worker = work.worker(1);

            faults.failAfter(writes);
            List<JsonObject> lines = TestKeyChange.finish(worker, one);
            isWhole = faults.wasNotNeeded();

            int failed = TestKeyChange.codesOf("key_change_step_failed", lines).size();
            assertEquals(isWhole ? 0 : 1, failed, "write " + writes);
            assertEquals(List.of("DONE 2 of 2"), TestKeyChange.state(one), "write " + writes);
            assertEquals(before, work.openKeys(one), "write " + writes);
            TestPlaces.free(vaults);
            writes++;
        }
        assertTrue(writes > LEAST_WRITES, "only " + writes + " writes");
    }

    /** The old bytes would be gone after the commit. */
    @Test
    void aRowThatIsNotAsItWasWrittenStopsTheChange() {
        Map<UUID, String> before = work.openKeys(user);
        faults.changeAfter(
                "UPDATE vault.data_key SET locked_key",
                """
                UPDATE vault.data_key
                   SET locked_key = set_byte(locked_key, 20, get_byte(locked_key, 20) # 1)
                 WHERE id = (SELECT id FROM vault.data_key WHERE record_type = 'period'
                              ORDER BY id LIMIT 1)
                """);

        List<JsonObject> lines = work.finish(user);

        assertEquals(List.of("not_as_written"), TestKeyChange.codesOf("key_change_stopped", lines));
        assertEquals(before, work.openKeys(user));
        assertEquals(1, TestKeyChange.oldKeys(user));
    }

    /** It opens, but the record needs the data key from before. */
    @Test
    void anotherDataKeyInTheRowStopsTheChange() {
        Map<UUID, String> before = work.openKeys(user);
        faults.changeAfter("UPDATE vault.data_key SET locked_key", work.anotherKey(user));

        List<JsonObject> lines = work.finish(user);

        assertEquals(List.of("not_as_written"), TestKeyChange.codesOf("key_change_stopped", lines));
        assertEquals(before, work.openKeys(user));
        assertEquals(1, TestKeyChange.oldKeys(user));
    }

    /** A batch that is too slow for the time limit would fail for ever with the same size. */
    @Test
    void afterAFaultTheNextBatchIsSmallerAndComesLater() throws Exception {
        User one = users.open();
        for (int year = 0; year < 120; year++) {
            users.users.connection.asUser(one.sub, TestPeriods::add);
        }
        users.replaceTheCode(one);
        KeyChangeRun worker = work.worker(KeyChangeEnd.MOST_ROWS);
        TestKeyChange.step(worker, one);

        failOnce(worker, one, Duration.ofSeconds(1));
        failOnce(worker, one, Duration.ofSeconds(10));

        List<Integer> sizes =
                TestKeyChange.finish(worker, one).stream()
                        .filter(line -> "batch".equals(line.getString("step")))
                        .map(line -> line.getInteger("count"))
                        .toList();
        assertEquals(KeyChangeMemory.LEAST_SIZE, sizes.getFirst());
        assertEquals(List.of("DONE 120 of 120"), TestKeyChange.state(one));
    }

    /** The next step begins again, and the one after it is a batch. */
    private void failOnce(KeyChangeRun worker, User one, Duration least) {
        faults.failAfter(0);
        TestKeyChange.step(worker, one);
        Duration wait = worker.queue().waitOf(one.vault().id()).orElseThrow();
        assertTrue(wait.compareTo(least) > 0, wait::toString);
        TestKeyChange.step(worker, one);
    }

    @ParameterizedTest
    @EnumSource(LostCommit.class)
    void afterAnUnknownEndTheStateComesFromTheDatabase(LostCommit how) {
        Map<UUID, String> before = work.openKeys(user);
        faults.loseTheCommitOf("DELETE FROM vault.old_vault_key", how);

        List<JsonObject> lines = work.finish(user);

        assertEquals(1, TestKeyChange.codesOf("key_change_step_failed", lines).size());
        assertEquals(List.of("DONE 4 of 4"), TestKeyChange.state(user));
        assertEquals(0, TestKeyChange.oldKeys(user));
        assertEquals(before, work.openKeys(user));
    }

    /** A fault that comes each minute must not fill the access log. */
    @Test
    void aLateChangeIsOneAlarmAlsoAfterAFault() {
        user.change("UPDATE vault.key_change SET started_at = now() - interval '25 hours'");
        faults.failAfter(2);

        List<JsonObject> lines = work.finish(user);

        assertEquals(1, TestKeyChange.codesOf("key_change_step_failed", lines).size());
        assertEquals(List.of("key_change_stopped"), TestKeyChange.codesOf("security_alarm", lines));
    }

    /** The worker has one thread for all vaults. */
    @Test
    void anErrorOfOneVaultDoesNotStopAnotherOne() throws Exception {
        User other = users.open();
        users.replaceTheCodeWithALabel(other);
        VaultId broken = user.vault().id();
        AtomicInteger errors = new AtomicInteger();
        KeyChangeRun worker = work.worker(new StepsWithAnError(work.steps(), broken, errors));
        worker.add(broken);

        TestKeyChange.finish(worker, other);

        assertTrue(errors.get() > 0, "no error came");
        assertEquals(List.of("DONE 1 of 1"), TestKeyChange.state(other));
        assertEquals(List.of("KEY_CHANGED 0 of 4"), TestKeyChange.state(user));
        Duration wait = worker.queue().waitOf(broken).orElseThrow();
        assertTrue(wait.compareTo(KeyChangeRun.PAUSE) > 0, wait::toString);
    }

    /** A fault in our code, which is no exception of the database. */
    private static final class StepsWithAnError extends KeyChangeSteps {

        private final KeyChangeSteps real;
        private final VaultId broken;
        private final AtomicInteger errors;

        StepsWithAnError(KeyChangeSteps real, VaultId broken, AtomicInteger errors) {
            super(null, null, null, null, null, null);
            this.real = real;
            this.broken = broken;
            this.errors = errors;
        }

        @Override
        KeyChangeStep next(Tx tx, VaultRef vault, OpenVault open, KeyChangeMemory before) {
            if (vault.id().equals(broken)) {
                errors.incrementAndGet();
                throw new StackOverflowError("TEST-error");
            }
            return real.next(tx, vault, open, before);
        }
    }
}
