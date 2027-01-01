package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.period.TestPeriods;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A key change comes to its end while the vault is open (docs/spec/01, section 16.1). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "NFR-02"})
class KeyChangeRunTest {

    private static final MethodKind CODE = MethodKind.VAULT_CODE;
    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;

    /** The begin, one batch, one batch without a row, and the test of all rows. */
    private static final int STEPS_BEFORE_THE_LAST = 4;

    private static KeyChangeUsers users;

    @Inject OpenVaults vaults;
    @Inject TestKeyChange work;
    @Inject KeyChangeRun real;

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
    void openAVaultWithRecords() throws Exception {
        user = users.open();
        for (int year = 0; year < 4; year++) {
            users.users.connection.asUser(user.sub, TestPeriods::add);
        }
    }

    @AfterEach
    void closeTheVaults() {
        KeyChangeUsers.switchOn();
        TestPlaces.free(vaults);
    }

    @Test
    void allRowsGetTheNewKeyAndTheOldOneGoes() throws Exception {
        users.replaceTheCodeWithALabel(user);
        assertEquals(List.of("KEY_CHANGED 0 of 5"), TestKeyChange.state(user));
        Map<UUID, String> before = work.openKeys(user);

        List<String> alarms = TestKeyChange.codesOf("security_alarm", work.finish(user));

        assertEquals(List.of(), alarms);
        assertEquals(List.of("DONE 5 of 5"), TestKeyChange.state(user));
        assertEquals(0, TestKeyChange.oldKeys(user));
        assertEquals("KEY_CHANGE_DONE", user.accessLog().getLast());
        assertEquals(before, work.openKeys(user));
        assertEquals(6, before.size());
        waitUntilTheOldKeyIsGone();
        assertEveryMethodOpens();
        assertEquals(before, work.openKeys(user));
    }

    private void waitUntilTheOldKeyIsGone() throws InterruptedException {
        for (int wait = 0; work.hasOldKey(user); wait++) {
            assertTrue(wait < 500, "the old key is still in memory");
            Thread.sleep(20);
        }
    }

    private void assertEveryMethodOpens() throws Exception {
        for (MethodKind kind : List.of(PAPER, CODE)) {
            TestPlaces.free(vaults);
            String key = kind == CODE ? KeyChangeUsers.NEW_KEY : TestKeys.RECOVERY_KEY;
            UnlockCall browser = UnlockCall.logIn(user.sub, Instant.now());
            assertEquals(200, browser.unlock(kind, key).statusCode());
        }
    }

    /**
     * One row at a time, and the vault closes after each step. Nothing is lost and nothing ends.
     */
    @Test
    void aLockAfterEachStepLosesNothing() throws Exception {
        users.replaceTheCodeWithALabel(user);
        Map<UUID, String> before = work.openKeys(user);

        int locks = 0;
        for (int steps = 1; TestKeyChange.oldKeys(user) > 0; steps++) {
            assertTrue(steps < 30, "the key change has no end");
            KeyChangeRun worker = work.worker(1);
            for (int step = 0; step < steps; step++) {
                TestKeyChange.step(worker, user);
            }
            TestPlaces.free(vaults);
            TestKeyChange.step(worker, user);
            assertTrue(worker.queue().waitOf(user.vault().id()).isEmpty(), "it waits for nothing");
            openAgain();
            assertEquals(before, work.openKeys(user), "after " + steps + " steps");
            locks++;
        }

        assertTrue(locks > 3, "only " + locks + " locks");
        assertEquals(List.of("DONE 5 of 5"), TestKeyChange.state(user));
    }

    /** The cookie of the browser opens the vault again. */
    private void openAgain() throws Exception {
        KeyChangeUsers.method(user, PAPER);
        assertTrue(work.isOpen(user));
    }

    @Test
    void aChangeThatRunsEndsAlsoWithoutTheFlag() throws Exception {
        users.replaceTheCodeWithALabel(user);
        KeyChangeUsers.switchOff();

        work.finish(user);

        assertEquals(List.of("DONE 5 of 5"), TestKeyChange.state(user));
    }

    /** The new version has the new key already, and its old row is gone. */
    @Test
    void aRecordThatChangesInTheMiddleIsNoFault() throws Exception {
        String paper = users.replaceTheCodeWithALabel(user);
        KeyChangeRun worker = work.worker(1);
        for (int step = 0; step < 3; step++) {
            TestKeyChange.step(worker, user);
        }

        assertEquals(200, KeyChangeUsers.name(user, paper, "TEST-other").statusCode());
        List<String> alarms =
                TestKeyChange.codesOf("security_alarm", TestKeyChange.finish(worker, user));

        assertEquals(List.of(), alarms);
        assertEquals(0, TestKeyChange.oldKeys(user));
        assertEquals("TEST-other", KeyChangeUsers.method(user, PAPER).getString("label"));
    }

    @Test
    void theNextKeyChangeRunsToItsEndToo() throws Exception {
        users.replaceTheCodeWithALabel(user);
        work.finish(user);
        Map<UUID, String> before = work.openKeys(user);

        users.replaceTheCode(user);
        work.finish(user);

        assertEquals(List.of("DONE 5 of 5", "DONE 5 of 5"), TestKeyChange.state(user));
        assertEquals(before, work.openKeys(user));
    }

    /** The worker has tested all rows of the first change. The second one needs its own test. */
    @Test
    void theNextKeyChangeUsesNothingOfTheMemoryOfTheFirst() throws Exception {
        users.replaceTheCodeWithALabel(user);
        KeyChangeRun worker = work.worker(KeyChangeEnd.MOST_ROWS);
        for (int step = 0; step < STEPS_BEFORE_THE_LAST; step++) {
            TestKeyChange.step(worker, user);
        }
        assertEquals(1, TestKeyChange.oldKeys(user));
        work.finish(user);
        Map<UUID, String> before = work.openKeys(user);
        users.replaceTheCode(user);
        TestKeyChange.setEpoch(user, "period", 1, 3);

        TestKeyChange.finish(worker, user);

        assertEquals(0, TestKeyChange.oldKeys(user));
        assertEquals(before, work.openKeys(user));
    }

    @Test
    void theRowsOfAnotherUserStayAsTheyAre() throws Exception {
        String rows = "SELECT md5(k::text) FROM vault.data_key k ORDER BY id";
        User other = users.open();
        users.users.connection.asUser(other.sub, TestPeriods::add);
        List<String> before = other.texts(rows);

        users.replaceTheCodeWithALabel(user);
        work.finish(user);

        assertEquals(before, other.texts(rows));
    }

    @Test
    void theWorkerOfTheServiceHearsOfTheChangeAndOfEachOpening() throws Exception {
        VaultId vault = user.vault().id();
        assertTrue(real.queue().waitOf(vault).isPresent(), "not after the unlock");
        takeOut(vault);

        users.replaceTheCode(user);

        assertTrue(real.queue().waitOf(vault).isPresent(), "not after the change");
        assertFalse(real.queue().waitOf(new VaultId(UUID.randomUUID())).isPresent());
    }

    /** No change runs yet, so the vault leaves the queue after one step. */
    private void takeOut(VaultId vault) throws InterruptedException {
        while (real.queue().waitOf(vault).isPresent()) {
            real.next();
        }
    }
}
