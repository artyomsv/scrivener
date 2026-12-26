package docvault.service.vault;

import static docvault.service.vault.AccountCall.stateOf;
import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.RowLocks;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

/** The deletion of an account together with another request of the same person. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("FR-16")
class DeleteAccountTogetherTest {

    private static final int ROUNDS = 5;

    private static final String OPEN_TASKS =
            "SELECT id::text FROM vault.deletion_task WHERE state IN ('PLANNED', 'RUNNING')";

    /** What the deletion does: it locks the vault, then the user, and closes the account. */
    private static final List<String> DELETION =
            List.of(
                    "SELECT id::text FROM vault.vault FOR NO KEY UPDATE",
                    "SELECT sub FROM vault.app_user FOR UPDATE",
                    "UPDATE vault.app_user SET state = 'CLOSING' RETURNING sub");

    private static UnlockUsers users;

    @Inject OpenVaults vaults;

    private final TestFlag flag = TestFlag.on(Features.ACCOUNT_DELETION);

    private User user;

    @BeforeAll
    static void connect() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @BeforeEach
    void addAUser() throws Exception {
        user = users.add();
    }

    @AfterEach
    void closeTheVaults() {
        flag.close();
        TestPlaces.free(vaults);
    }

    @RepeatedTest(ROUNDS)
    void ofTwoRequestsOneMakesTheTask() throws Exception {
        AccountCall desktop = AccountCall.withAFreshLogin(user.sub);
        AccountCall phone = AccountCall.withAFreshLogin(user.sub);

        assertEquals(List.of(202, 409), together(desktop::delete, phone::delete));

        assertEquals(1, user.texts(OPEN_TASKS).size());
    }

    /** Each order is good. The account is never closing without a task, and never the other way. */
    @RepeatedTest(ROUNDS)
    void aNewRequestAndACancelLeaveNoHalfState() throws Exception {
        AccountCall desktop = AccountCall.withAFreshLogin(user.sub);
        AccountCall phone = AccountCall.withAFreshLogin(user.sub);
        assertEquals(202, desktop.delete().statusCode());

        List<Integer> answers = together(phone::delete, desktop::cancel);

        boolean isCancelLast = answers.equals(List.of(200, 409));
        assertTrue(isCancelLast || answers.equals(List.of(200, 202)), answers::toString);
        assertEquals(isCancelLast ? "ACTIVE" : "CLOSING PLANNED", stateOf(desktop.account()));
        assertEquals(isCancelLast ? 0 : 1, user.texts(OPEN_TASKS).size());
    }

    /** The key came before the deletion, and the session would start after it. */
    @Test
    void anUnlockAtTheSameTimeStartsNoSession() throws Exception {
        String check = user.browser.start(MethodKind.VAULT_CODE);

        HttpResponse<String> answer =
                duringTheDeletion(user.sub, () -> user.browser.send(check, TestKeys.CODE_KEY));

        user.assertNoSession(409, "account_closing", answer);
        assertFalse(vaults.openNow().contains(user.vault().id()));
        assertFalse(user.accessLog().contains("VAULT_UNLOCKED"));
    }

    /** The task would not name this vault. */
    @Test
    void aNewVaultAtTheSameTimeIsRefused() throws Exception {
        String sub = users.users.add();
        AccountCall browser = AccountCall.withAFreshLogin(sub);

        HttpResponse<String> answer =
                duringTheDeletion(sub, () -> VaultCall.postBy(browser.browser(), "{}"));

        assertRefused(409, "account_closing", answer);
        assertFalse(users.users.hasAVault(sub));
    }

    /** The unlock ends first, and then the deletion ends its session. */
    @RepeatedTest(ROUNDS)
    void anUnlockAndADeletionLeaveNoSession() throws Exception {
        AccountCall phone = AccountCall.withAFreshLogin(user.sub);
        String check = user.browser.start(MethodKind.VAULT_CODE);

        List<Integer> answers =
                together(() -> user.browser.send(check, TestKeys.CODE_KEY), phone::delete);

        assertTrue(
                Set.of(List.of(200, 202), List.of(202, 409)).contains(answers), answers::toString);
        assertEquals(0, user.sessions());
        assertEquals("CLOSING PLANNED", stateOf(phone.account()));
    }

    /** The request has passed its first checks and waits for the rows of the deletion. */
    private HttpResponse<String> duringTheDeletion(
            String sub, Callable<HttpResponse<String>> request) throws Exception {
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<HttpResponse<String>> answer =
                    users.connection.asUser(
                            sub,
                            tx -> {
                                for (String sql : DELETION) {
                                    tx.list(sql, Binder.NONE, row -> row.getString(1));
                                }
                                Future<HttpResponse<String>> sent = thread.submit(request);
                                RowLocks.untilOneWaits();
                                return sent;
                            });
            return answer.get();
        }
    }

    /** The two states, the smaller one first. */
    private static List<Integer> together(
            Callable<HttpResponse<String>> one, Callable<HttpResponse<String>> other)
            throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> answers =
                    Stream.of(one, other)
                            .map(request ->
                                    threads.submit(() -> {
                                        start.await();
                                        return request.call().statusCode();
                                    }))
                            .toList();
            return Stream.of(answers.getFirst().get(), answers.getLast().get()).sorted().toList();
        }
    }
}
