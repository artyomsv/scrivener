package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.made;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

/**
 * The way of a person through several requests: the set-up, the lock and the next unlock. Also the
 * same key two times at the same moment, and a fault after the writes of a test.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "FR-06", "FR-17"})
class LockAndUnlockTest {

    private static final MethodKind CODE = MethodKind.VAULT_CODE;
    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;

    private static final String METHODS =
            "SELECT kind || ' ' || state FROM vault.unlock_method ORDER BY kind DESC, state";

    private static UnlockUsers users;

    @Inject OpenVaults vaults;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    /** The next unlock waits until the old key is gone. */
    @Test
    void afterALockEachOfTheTwoKeysOpensTheVaultAgain() throws Exception {
        User user = users.addWithNewVault();
        UnlockCall browser = user.browser;
        String record = "/api/test-needs/session/" + user.vault().id().value();
        setUp(browser, CODE, TestKeys.CODE_KEY);
        setUp(browser, PAPER, TestKeys.RECOVERY_KEY);
        assertEquals(200, browser.browser().get(record).statusCode());

        assertUnlocksAfterALock(user, record, CODE, TestKeys.CODE_KEY);
        assertUnlocksAfterALock(user, record, PAPER, TestKeys.RECOVERY_KEY);

        assertEquals(
                List.of(
                        "VAULT_LOCKED",
                        "VAULT_UNLOCKED",
                        "VAULT_LOCKED",
                        "RECOVERY_KEY_USED",
                        "VAULT_UNLOCKED"),
                user.accessLog().stream().skip(4).toList());
    }

    private void assertUnlocksAfterALock(User user, String record, MethodKind kind, String key)
            throws Exception {
        UnlockCall browser = user.browser;
        assertEquals(204, browser.lock().statusCode());
        assertRefused(423, "vault_locked", browser.browser().get(record));
        assertEquals("LOCKED", browser.browser().me().getString("appState"));
        assertFalse(vaults.openNow().contains(user.vault().id()));

        assertEquals(200, browser.keepCookie(browser.unlock(kind, key)).statusCode());

        assertEquals(200, browser.browser().get(record).statusCode());
        assertEquals("OPEN", browser.browser().me().getString("appState"));
    }

    @RepeatedTest(5)
    void ofTwoEqualKeysAtTheSameTimeOneMakesTheVaultKey() throws Exception {
        User user = users.addWithNewVault();
        UnlockCall browser = user.browser;
        String check = start(browser, CheckPurpose.ENROL_METHOD, browser.addMethod(CODE));

        assertEquals(List.of(200, 409), sendTwice(browser, check));

        assertEquals(List.of("VAULT_CODE ENROLLED"), user.texts(METHODS));
        assertEquals(1, user.sessions());
        assertEquals(List.of("VAULT_CREATED", "VAULT_UNLOCKED"), user.accessLog());
        boolean opens =
                users.connection.asUser(
                        user.sub, tx -> TestKeys.openTheSameVault(tx, TestKeys.CODE_KEY));
        assertTrue(opens);
    }

    @RepeatedTest(5)
    void ofTwoEqualTestsAtTheSameTimeOneActivatesTheMethod() throws Exception {
        User user = users.addWithNewVault();
        UnlockCall browser = user.browser;
        String code = browser.addMethod(CODE);
        browser.enrol(CODE, code, TestKeys.CODE_KEY);
        String check = start(browser, CheckPurpose.TEST_METHOD, code);

        assertEquals(List.of(200, 409), sendTwice(browser, check));

        assertEquals(List.of("VAULT_CODE ACTIVE"), user.texts(METHODS));
        assertEquals(List.of("VAULT_CREATED", "VAULT_UNLOCKED", "METHOD_ADDED"), user.accessLog());
    }

    /** The key of the content is there already, so the last step of the set-up fails. */
    @Test
    void aFaultAtTheEndOfTheSetUpLeavesAllAsItWas() throws Exception {
        User user = users.addWithNewVault();
        UnlockCall browser = user.browser;
        setUp(browser, CODE, TestKeys.CODE_KEY);
        String paper = browser.addMethod(PAPER);
        browser.enrol(PAPER, paper, TestKeys.RECOVERY_KEY);
        user.change(
                """
                INSERT INTO vault.data_key
                  (id, vault_id, record_type, record_id, part, version, epoch, locked_key)
                SELECT gen_random_uuid(), id, 'vault', id, 'content', version, epoch, '\\x01'
                  FROM vault.vault
                """);
        List<String> before = user.accessLog();

        assertRefused(500, "internal_error", browser.test(PAPER, paper, TestKeys.RECOVERY_KEY));

        assertEquals(List.of("VAULT_CODE ACTIVE", "RECOVERY_KEY ENROLLED"), user.texts(METHODS));
        assertEquals(List.of("SETUP"), user.texts("SELECT state FROM vault.vault"));
        assertEquals(List.of("STARTED", "USED", "USED", "USED"), user.checks());
        assertEquals(before, user.accessLog());

        user.change("DELETE FROM vault.data_key WHERE record_type = 'vault'");
        assertEquals(200, browser.test(PAPER, paper, TestKeys.RECOVERY_KEY).statusCode());
        assertEquals(List.of("ACTIVE"), user.texts("SELECT state FROM vault.vault"));
    }

    private static void setUp(UnlockCall browser, MethodKind kind, String key) throws Exception {
        String method = browser.addMethod(kind);
        assertEquals(200, browser.enrol(kind, method, key).statusCode());
        assertEquals(200, browser.test(kind, method, key).statusCode());
    }

    private static String start(UnlockCall browser, CheckPurpose purpose, String method)
            throws Exception {
        return made(browser.start(purpose, CODE, method)).getString("id");
    }

    private static List<Integer> sendTwice(UnlockCall browser, String check) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        Callable<Integer> send =
                () -> {
                    start.await(30, TimeUnit.SECONDS);
                    return browser.send(check, TestKeys.CODE_KEY).statusCode();
                };
        List<Integer> answers = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            for (Future<Integer> answer : threads.invokeAll(List.of(send, send))) {
                answers.add(answer.get());
            }
        }
        return answers.stream().sorted().toList();
    }
}
