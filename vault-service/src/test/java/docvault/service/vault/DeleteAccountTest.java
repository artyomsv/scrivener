package docvault.service.vault;

import static docvault.service.vault.AccountCall.answerOf;
import static docvault.service.vault.AccountCall.stateOf;
import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.log.LogLines;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.web.ChangesCall;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * POST and DELETE /api/account/deletion with one request at a time (docs/spec/02, section 14.2).
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-16", "FR-18", "NFR-14"})
class DeleteAccountTest {

    private static final String TASKS =
            """
            SELECT concat_ws(' ', state, step, due_at - created_at, vault_id IS NULL)
              FROM vault.deletion_task WHERE target_type = 'ACCOUNT' ORDER BY created_at, id
            """;

    private static final String WAITS = "PLANNED NEW 7 days f";
    private static final String RUNS = "RUNNING NEW 00:00:00 f";
    private static final Duration OLD = Duration.ofMinutes(6);

    private static UnlockUsers users;

    @Inject OpenVaults vaults;

    private TestFlag flag;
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
    void turnTheFlagOn() throws Exception {
        flag = TestFlag.on(Features.ACCOUNT_DELETION);
        user = users.add();
    }

    @AfterEach
    void closeTheVaults() {
        flag.close();
        TestPlaces.free(vaults);
    }

    @Test
    void withACheckTheDeletionRunsAtOnce() throws Exception {
        AccountCall browser = AccountCall.withAnOpenVault(user);
        Instant before = Instant.now().minus(Duration.ofMinutes(1));

        HttpResponse<String> answer = browser.delete(browser.passed(CheckPurpose.DELETE_ACCOUNT));

        JsonObject account = answerOf(202, answer);
        assertEquals("CLOSING RUNNING", stateOf(account));
        Instant due = account.getJsonObject("deletion").getInstant("dueAt");
        assertTrue(due.isAfter(before) && due.isBefore(Instant.now().plusSeconds(60)));
        assertEquals(account, browser.account());
        assertEquals(List.of(RUNS), user.texts(TASKS));
        assertEquals(1, UnlockCall.vaultCookies(answer).size(), "the cookie is deleted");
        assertEverythingIsClosed(browser);
        assertRefused(409, "state_conflict", browser.cancel());
        assertEquals("CLOSING RUNNING", stateOf(browser.account()));
    }

    /** The open vault is in another browser. */
    @Test
    void withAFreshLoginItWaitsSevenDays() throws Exception {
        AccountCall desktop = AccountCall.withAnOpenVault(user);
        AccountCall phone = AccountCall.withAFreshLogin(user.sub);

        JsonObject account = answerOf(202, phone.delete());

        assertEquals("CLOSING PLANNED", stateOf(account));
        Instant due = account.getJsonObject("deletion").getInstant("dueAt");
        assertTrue(due.isAfter(Instant.now().plus(Duration.ofDays(7)).minusSeconds(60)));
        assertEquals(List.of(WAITS), user.texts(TASKS));
        assertEquals(account, desktop.account());
        assertEverythingIsClosed(desktop);
    }

    private void assertEverythingIsClosed(AccountCall browser) throws Exception {
        assertEquals(0, user.sessions());
        assertFalse(vaults.openNow().contains(user.vault().id()));
        assertEquals("CLOSING", browser.browser().me().getString("appState"));
        for (String path : List.of("/api/vault", "/api/periods", "/api/vault/sessions")) {
            assertRefused(409, "account_closing", browser.browser().get(path));
        }
        assertEquals(List.of("ACTIVE"), user.texts("SELECT state FROM vault.vault"));
        assertEquals(
                List.of("ACCOUNT_CLOSING"),
                user.texts(
                        "SELECT reason FROM audit.access_log WHERE action = 'VAULT_LOCKED'"
                                + " AND log_user_id = (SELECT log_user_id FROM vault.app_user)"));
        assertEquals("ACCOUNT_DELETION_PLANNED", user.accessLog().getLast());
    }

    @Test
    void anOldLoginIsRefusedAndMakesNoTask() throws Exception {
        AccountCall open = AccountCall.withAnOpenVault(user);
        for (AccountCall browser : List.of(AccountCall.logIn(user.sub, OLD), open)) {
            assertRefused(403, "fresh_login_required", browser.delete());
        }
        assertNothingHappened();
        assertEquals(1, user.sessions());
    }

    /** With the normal login: the person can have lost each key of the vault. */
    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "SETUP"})
    void aCancelBringsTheAccountBack(String state) throws Exception {
        if (state.equals("SETUP")) {
            user = users.addWithNewVault();
        }
        answerOf(202, AccountCall.withAFreshLogin(user.sub).delete());
        AccountCall browser = AccountCall.logIn(user.sub, Duration.ofHours(1));

        JsonObject account = answerOf(200, browser.cancel());

        assertEquals("ACTIVE", stateOf(account));
        assertEquals(account, browser.account());
        assertEquals(List.of("CANCELLED NEW 7 days f"), user.texts(TASKS));
        assertEquals("ACCOUNT_DELETION_CANCELLED", user.accessLog().getLast());
        assertEquals(List.of(state), user.texts("SELECT state FROM vault.vault"));
        assertRefused(409, "state_conflict", browser.cancel());
        if (state.equals("ACTIVE")) {
            assertEquals(200, user.unlock().statusCode());
        }
    }

    /** The login is fresh here, and still a request with a check never falls back to it. */
    @Test
    void aLockBetweenTheCheckAndTheDeletionRefuses() throws Exception {
        AccountCall browser = freshLoginWithAnOpenVault();
        String check = browser.passed(CheckPurpose.DELETE_ACCOUNT);
        assertEquals(204, new UnlockCall(browser.browser()).lock().statusCode());

        assertRefused(423, "vault_locked", browser.delete(check));

        assertNothingHappened();
        assertTrue(user.checks().contains("PASSED"), "the check is as it was");
    }

    @Test
    void aWrongCheckRefusesAlsoWithAFreshLogin() throws Exception {
        AccountCall browser = freshLoginWithAnOpenVault();
        String other = browser.passed(CheckPurpose.EXPORT);

        for (String check : List.of(other, UUID.randomUUID().toString(), "CANARY-check", "")) {
            assertRefused(403, "fresh_check_required", browser.delete(check));
        }

        assertNothingHappened();
    }

    /** The service can start again between the check and the deletion. */
    @Test
    void afterARestartTheCheckIsStillGood() throws Exception {
        AccountCall browser = AccountCall.withAnOpenVault(user);
        String check = browser.passed(CheckPurpose.DELETE_ACCOUNT);
        TestPlaces.free(vaults);

        assertEquals("CLOSING RUNNING", stateOf(answerOf(202, browser.delete(check))));
    }

    /** The first answer can be lost on its way. The check is used, and the session has ended. */
    @Test
    void aRepeatedRequestGetsTheSameAnswer() throws Exception {
        AccountCall browser = AccountCall.withAnOpenVault(user);
        String check = browser.passed(CheckPurpose.DELETE_ACCOUNT);
        String key = UUID.randomUUID().toString();
        JsonObject first = answerOf(202, browser.delete(check, key));

        assertEquals(first, answerOf(202, browser.delete(check, key)));

        assertRefused(423, "vault_locked", browser.delete(check));
        assertEquals(List.of(RUNS), user.texts(TASKS));
    }

    @Test
    void aSecondRequestMakesNoSecondTask() throws Exception {
        AccountCall browser = AccountCall.withAFreshLogin(user.sub);
        String key = UUID.randomUUID().toString();
        answerOf(202, browser.delete(null, key));

        assertRefused(409, "state_conflict", browser.delete());
        assertEquals("ACTIVE", stateOf(answerOf(200, browser.cancel())));

        // The old request comes late. It is no new wish, so the account stays.
        assertEquals("ACTIVE", stateOf(answerOf(202, browser.delete(null, key))));
        assertEquals(1, user.texts(TASKS).size());
        assertEquals("CLOSING PLANNED", stateOf(answerOf(202, browser.delete())));
        assertEquals(2, user.texts(TASKS).size());
    }

    @Test
    void userBNeitherSeesNorCancelsTheTaskOfA() throws Exception {
        answerOf(202, AccountCall.withAFreshLogin(user.sub).delete());
        User other = users.add();
        AccountCall browserOfB = AccountCall.withAFreshLogin(other.sub);

        assertEquals("ACTIVE", stateOf(browserOfB.account()));
        assertRefused(409, "state_conflict", browserOfB.cancel());
        answerOf(202, browserOfB.delete());
        answerOf(200, browserOfB.cancel());

        assertEquals(List.of(WAITS), user.texts(TASKS));
        assertEquals(List.of("CLOSING"), user.texts("SELECT state FROM vault.app_user"));
    }

    @Test
    void aUserWithoutAVaultCanDeleteTheAccountToo() throws Exception {
        String sub = users.users.add();
        AccountCall browser = AccountCall.withAFreshLogin(sub);
        assertRefused(423, "vault_locked", browser.delete(UUID.randomUUID().toString()));

        assertEquals("CLOSING PLANNED", stateOf(answerOf(202, browser.delete())));

        assertEquals("CLOSING", browser.browser().me().getString("appState"));
        assertRefused(409, "account_closing", VaultCall.postBy(browser.browser(), "{}"));
        assertEquals("ACTIVE", stateOf(answerOf(200, browser.cancel())));
        assertEquals("NO_VAULT", browser.browser().me().getString("appState"));
    }

    /** The flag hides the way in. A person whose deletion waits still has the way out. */
    @Test
    void withoutTheFlagOnlyTheCancelWorks() throws Exception {
        AccountCall browser = AccountCall.withAFreshLogin(user.sub);
        flag.close();
        assertRefused(404, "not_found", browser.delete());
        assertNothingHappened();
        flag = TestFlag.on(Features.ACCOUNT_DELETION);
        answerOf(202, browser.delete());
        flag.close();

        assertEquals("CLOSING PLANNED", stateOf(browser.account()));
        assertEquals("ACTIVE", stateOf(answerOf(200, browser.cancel())));
    }

    @Test
    void theOtherBrowsersHearOfBoth() throws Exception {
        AccountCall.withAnOpenVault(user);
        String session = user.texts("SELECT id::text FROM session.vault_session").getFirst();
        AccountCall phone = AccountCall.withAFreshLogin(user.sub);
        ChangesCall desktop =
                ChangesCall.startedBy(AccountCall.withAFreshLogin(user.sub).browser());
        String account = "account " + user.vault().id().value();

        answerOf(202, phone.delete());
        assertEquals(Set.of(account, "vault_session " + session), Set.copyOf(desktop.nextItems()));
        answerOf(200, phone.cancel());
        assertEquals(List.of(account), desktop.nextItems());
    }

    /** T-CAN-01: a check is a secret for its 2 minutes. */
    @Test
    void theLogHoldsNoCheckAndNoText() throws Exception {
        AccountCall browser = AccountCall.withAnOpenVault(user);
        String check = browser.passed(CheckPurpose.DELETE_ACCOUNT);

        List<JsonObject> lines =
                LogLines.ofRequests(() ->
                        UnlockUsers.done(() -> {
                            assertRefused(
                                    403, "fresh_check_required", browser.delete("CANARY-check"));
                            return answerOf(202, browser.delete(check));
                        }));

        String all = lines.toString();
        assertTrue(all.contains(AccountCall.PATH), all);
        assertFalse(all.contains("CANARY-") || all.contains(check), all);
        assertFalse(all.contains(user.sub), all);
    }

    private AccountCall freshLoginWithAnOpenVault() throws Exception {
        AccountCall browser = AccountCall.withAFreshLogin(user.sub);
        UnlockCall call = new UnlockCall(browser.browser());
        HttpResponse<String> answer = call.unlock(MethodKind.VAULT_CODE, TestKeys.CODE_KEY);
        assertEquals(200, call.keepCookie(answer).statusCode());
        return browser;
    }

    private void assertNothingHappened() {
        assertEquals(List.of(), user.texts(TASKS));
        assertEquals(List.of("ACTIVE"), user.texts("SELECT state FROM vault.app_user"));
        assertFalse(user.accessLog().contains("ACCOUNT_DELETION_PLANNED"));
    }
}
