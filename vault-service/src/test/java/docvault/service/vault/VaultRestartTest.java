package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.made;
import static docvault.service.vault.VaultCall.postBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

/** A person who lost the vault code during the set-up starts again with an empty vault. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-11", "NFR-10"})
class VaultRestartTest {

    private static final String RESTART = "{\"restart\": true}";

    private static final String VAULT = "SELECT id || ' ' || state FROM vault.vault";

    private static UnlockUsers users;

    @Inject OpenVaults vaults;

    private ReplaceCall setUp;
    private User user;
    private VaultId old;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    /** The code is ACTIVE, the recovery key is ENROLLED, and the vault is open. */
    @BeforeEach
    void makeTheOldVault() throws Exception {
        setUp = ReplaceCall.setUp(users);
        user = setUp.user();
        old = user.vault().id();
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @Test
    void nothingOfTheOldVaultIsLeft() throws Exception {
        assertTrue(AllRows.text().contains(rowOf(old)));
        assertTrue(vaults.openNow().contains(old));

        HttpResponse<String> answer = postBy(user.browser.browser(), RESTART);

        String id = made(answer).getString("id");
        assertNotEquals(old.value().toString(), id);
        assertEquals(List.of(id + " SETUP"), user.texts(VAULT));
        assertFalse(AllRows.text().contains(rowOf(old)));
        assertFalse(vaults.openNow().contains(old));
        assertEquals(1, UnlockCall.vaultCookies(answer).size());
        assertTrue(UnlockCall.vaultCookies(answer).getFirst().contains("Max-Age=0"));
        assertEquals(
                List.of("VAULT_LOCKED", "METHOD_REMOVED", "METHOD_REMOVED", "VAULT_CREATED"),
                user.accessLog().stream().skip(3).toList());
    }

    /** The old cookie of the browser is of no use, and the old code does not open the new vault. */
    @Test
    void theNewVaultGoesThroughTheWholeSetUp() throws Exception {
        UnlockCall browser = user.browser;
        String id = made(postBy(browser.browser(), RESTART)).getString("id");
        assertRefused(
                423,
                "vault_locked",
                browser.browser().get("/api/test-needs/session/" + old.value()));
        String newCode = "TEST-unlock-key-of-32-bytes-0003";

        for (MethodKind kind : MethodKind.values()) {
            String key = kind == MethodKind.VAULT_CODE ? newCode : TestKeys.RECOVERY_KEY;
            String method = browser.addMethod(kind);
            ReplaceCall.assertDone(browser.enrol(kind, method, key));
            ReplaceCall.assertDone(browser.test(kind, method, key));
        }

        assertEquals(List.of(id + " ACTIVE"), user.texts(VAULT));
        assertEquals(204, browser.lock().statusCode());
        assertRefused(
                422, "unlock_failed", browser.unlock(MethodKind.VAULT_CODE, TestKeys.CODE_KEY));
        ReplaceCall.assertDone(browser.keepCookie(browser.unlock(MethodKind.VAULT_CODE, newCode)));
    }

    @Test
    void anActiveVaultStaysAsItIsAndOpen() throws Exception {
        UnlockCall browser = user.browser;
        ReplaceCall.assertDone(
                browser.test(MethodKind.RECOVERY_KEY, setUp.paper(), TestKeys.RECOVERY_KEY));
        List<String> before = setUp.state();
        List<String> log = user.accessLog();

        HttpResponse<String> answer = postBy(browser.browser(), RESTART);

        assertRefused(409, "vault_exists", answer);
        assertEquals(List.of(), UnlockCall.vaultCookies(answer));
        assertEquals(before, setUp.state());
        assertEquals(log, user.accessLog());
        assertEquals("OPEN", browser.browser().me().getString("appState"));
    }

    @Test
    void theVaultOfAnotherUserIsNotTouched() throws Exception {
        ReplaceCall other = ReplaceCall.setUp(users);
        List<String> before = other.state();
        List<String> log = other.user().accessLog();

        made(postBy(user.browser.browser(), RESTART));

        assertEquals(before, other.state());
        assertEquals(log, other.user().accessLog());
        assertTrue(vaults.openNow().contains(other.user().vault().id()));
    }

    /** A lost answer comes again after the person went on. */
    @Test
    void theSameRequestAgainKeepsTheNewVaultAndItsCookie() throws Exception {
        UnlockCall browser = user.browser;
        String key = UUID.randomUUID().toString();
        String id = made(postBy(browser.browser(), RESTART, key)).getString("id");
        String method = browser.addMethod(MethodKind.VAULT_CODE);
        ReplaceCall.assertDone(browser.enrol(MethodKind.VAULT_CODE, method, TestKeys.CODE_KEY));

        HttpResponse<String> again = postBy(browser.browser(), RESTART, key);

        assertEquals(id, made(again).getString("id"));
        assertEquals(List.of(), UnlockCall.vaultCookies(again));
        assertEquals(1, user.sessions());
    }

    /** The last test makes the vault ACTIVE. Then it stays, or the test finds no vault. */
    @RepeatedTest(5)
    void theLastTestAndTheRestartAtTheSameTimeLeaveOneOfTheTwo() throws Exception {
        UnlockCall browser = user.browser;
        String check =
                made(browser.start(
                                CheckPurpose.TEST_METHOD, MethodKind.RECOVERY_KEY, setUp.paper()))
                        .getString("id");
        CyclicBarrier start = new CyclicBarrier(2);
        int tested;
        int restarted;
        try (ExecutorService both = Executors.newFixedThreadPool(2)) {
            Future<Integer> test =
                    both.submit(() -> {
                        start.await(30, TimeUnit.SECONDS);
                        return browser.send(check, TestKeys.RECOVERY_KEY).statusCode();
                    });
            Future<Integer> restart =
                    both.submit(() -> {
                        start.await(30, TimeUnit.SECONDS);
                        return postBy(browser.browser(), RESTART).statusCode();
                    });
            tested = test.get();
            restarted = restart.get();
        }

        if (tested == 200) {
            assertEquals(409, restarted);
            assertEquals(List.of(old.value() + " ACTIVE"), user.texts(VAULT));
            assertEquals("OPEN", browser.browser().me().getString("appState"));
            return;
        }
        assertTrue(List.of(404, 423).contains(tested), "the test found no vault: " + tested);
        assertEquals(201, restarted);
        assertNotEquals(old, user.vault().id());
        assertEquals(List.of(user.vault().id().value() + " SETUP"), user.texts(VAULT));
    }

    /** How a row of the vault looks in the text of all rows. */
    private static String rowOf(VaultId id) {
        return "<vault_id>" + id.value() + "</vault_id>";
    }
}
