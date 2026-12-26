package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.made;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.db.Tx;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.BetweenCheckAndWrite.Change;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

/**
 * The key change of a replacement in the set-up, and something else at the same time. The change
 * has checked the list and waits before its first write, so the order is always the same.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-14", "NFR-02", "NFR-09"})
class ReplaceTogetherTest {

    private static final MethodKind CODE = MethodKind.VAULT_CODE;
    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;
    private static final long LONG_SECONDS = 30;
    private static final String EPOCH = "SELECT epoch::text FROM vault.vault";

    private static UnlockUsers users;

    @Inject OpenVaults vaults;

    private ReplaceCall call;
    private User user;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void enrolThePaper() throws Exception {
        call = ReplaceCall.setUp(users);
        user = call.user();
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    /** The person who changed the key has its other half. The new vault key must not go there. */
    @Test
    void aKeyThatChangesNowDoesNotGetTheNewVaultKey() throws Exception {
        byte[] foreign =
                TestKeys.publicKeyOf(
                        user.vault(), new MethodId(UUID.fromString(call.code())), PAPER);

        made(replaceDuring(() -> BetweenCheckAndWrite.changeTheKeyOf(call.code(), foreign)));

        assertThrows(
                NoSuchElementException.class,
                () -> call.opened(call.code(), TestKeys.RECOVERY_KEY));
        assertTheListIsDamaged();
    }

    @Test
    void aMethodThatComesNowIsSeen() throws Exception {
        made(replaceDuring(() -> BetweenCheckAndWrite.addActive(PAPER, call.code())));

        assertTheListIsDamaged();
    }

    @Test
    void aMethodThatGoesNowStopsTheChange() throws Exception {
        assertRefused(
                409,
                "method_list_damaged",
                replaceDuring(() -> BetweenCheckAndWrite.remove(call.code())));

        assertEquals(List.of("1"), user.texts(EPOCH));
        assertEquals("SECURITY_ALARM", user.accessLog().getLast());
    }

    /** The lock does not wait. The change finds no session at its end and is rolled back. */
    @Test
    void aLockStopsTheChange() throws Exception {
        HttpResponse<String> answer =
                replaceDuring(() -> assertEquals(204, user.browser.lock().statusCode()));

        assertRefused(423, "vault_locked", answer);
        assertEquals(List.of("1"), user.texts(EPOCH));
        assertEquals(0, user.sessions());
        assertEquals("VAULT_LOCKED", user.accessLog().getLast());
        ReplaceCall.assertDone(user.browser.keepCookie(user.unlock()));
        ReplaceCall.assertDone(user.browser.test(PAPER, call.paper(), TestKeys.RECOVERY_KEY));
    }

    @Test
    void aTestThatComesDuringTheChangeFindsNoMethod() throws Exception {
        String test = startedTest();
        CompletableFuture<HttpResponse<String>> tested = new CompletableFuture<>();

        made(
                replaceDuring(() ->
                        inAnotherThread(
                                tested, () -> user.browser.send(test, TestKeys.RECOVERY_KEY))));

        assertRefused(422, "unlock_failed", tested.get(LONG_SECONDS, TimeUnit.SECONDS));
        assertEquals(List.of("2"), user.texts(EPOCH));
    }

    /** The test ends the set-up, so the paper is ACTIVE and nothing removes it. */
    @Test
    void aReplacementThatComesDuringTheTestIsRefused() throws Exception {
        String test = startedTest();
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        CompletableFuture<HttpResponse<String>> replaced = new CompletableFuture<>();

        ReplaceCall.assertDone(
                new BetweenCheckAndWrite(users, user)
                        .make(
                                call.paper(),
                                () -> user.browser.send(test, TestKeys.RECOVERY_KEY),
                                () -> inAnotherThread(replaced, () -> call.replace(check))));

        assertRefused(403, "fresh_check_required", replaced.get(LONG_SECONDS, TimeUnit.SECONDS));
        assertEquals(List.of("1"), user.texts(EPOCH));
        assertEquals("OPEN", user.browser.browser().me().getString("appState"));
    }

    /** The request saw an UNTESTED key, and then another request enrolled it. */
    @Test
    void aKeyThatIsEnrolledNowNeedsAFreshCheck() throws Exception {
        String second =
                made(call.replace(call.check(CheckPurpose.REPLACE_RECOVERY_KEY))).getString("id");
        MethodId id = new MethodId(UUID.fromString(second));

        HttpResponse<String> answer =
                new BetweenCheckAndWrite(users, user)
                        .make(tx -> enrol(tx, id), () -> call.add(PAPER, second, null), () -> {});

        assertRefused(403, "fresh_check_required", answer);
        assertEquals(List.of("2"), user.texts(EPOCH));
    }

    @RepeatedTest(5)
    void ofTwoReplacementsAtTheSameTimeOneIsDone() throws Exception {
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        List<Integer> answers;
        try (ExecutorService both = Executors.newFixedThreadPool(2)) {
            Future<Integer> one = both.submit(() -> call.replace(check).statusCode());
            Future<Integer> two = both.submit(() -> call.replace(check).statusCode());
            answers = Stream.of(one.get(), two.get()).sorted().toList();
        }

        assertEquals(List.of(201, 404), answers);
        assertEquals(List.of("2 RELOCK DONE 1 1"), user.texts(ReplaceCall.CHANGES));
        assertEquals(2, VaultCall.read(user.browser.browser()).getJsonArray("methods").size());
        assertNotEquals(
                call.paper(),
                user.texts("SELECT id::text FROM vault.unlock_method WHERE state = 'UNTESTED'")
                        .getFirst());
    }

    private HttpResponse<String> replaceDuring(Change change) throws Exception {
        String check = call.check(CheckPurpose.REPLACE_RECOVERY_KEY);
        return new BetweenCheckAndWrite(users, user)
                .make(call.paper(), () -> call.replace(check), change);
    }

    private static int enrol(Tx tx, MethodId id) {
        VaultRef vault = new VaultDao().lockMyRow(tx).orElseThrow().ref();
        byte[] bytes = new byte[32];
        return new UnlockMethodDao().enrol(tx, vault, id, bytes, bytes) ? 1 : 0;
    }

    private String startedTest() throws Exception {
        return made(user.browser.start(CheckPurpose.TEST_METHOD, PAPER, call.paper()))
                .getString("id");
    }

    private interface Sending {
        HttpResponse<String> send() throws Exception;
    }

    private static void inAnotherThread(
            CompletableFuture<HttpResponse<String>> answer, Sending request) {
        Thread.ofVirtual()
                .start(() -> {
                    try {
                        answer.complete(request.send());
                    } catch (Exception e) {
                        answer.completeExceptionally(e);
                    }
                });
    }

    private void assertTheListIsDamaged() throws Exception {
        String check = call.started(CheckPurpose.REPLACE_RECOVERY_KEY, CODE);
        assertRefused(409, "method_list_damaged", user.browser.send(check, TestKeys.CODE_KEY));
        assertEquals("SECURITY_ALARM", user.accessLog().getLast());
    }
}
