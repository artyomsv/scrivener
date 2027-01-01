package docvault.service.vault;

import static docvault.service.vault.AccountCall.answerOf;
import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.postBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.db.StoredRow;
import docvault.service.db.Tx;
import docvault.service.db.UserRows;
import docvault.service.deletion.AccountRound;
import docvault.service.log.LogLines;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.web.ChangesCall;
import docvault.service.web.TestClock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A browser whose login was made before Keycloak deleted it. Its token is still good for some
 * minutes (docs/spec/02, section 14.2, "An old login"). What Keycloak itself refuses is in
 * KeycloakDeletedAccountTest.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-16", "NFR-11"})
class DeletedAccountLoginTest {

    private static final Set<String> ONLY_THE_TASK = Set.of("vault.deletion_task");

    private static UnlockUsers users;

    @Inject OpenVaults vaults;
    @Inject AccountRound round;
    @Inject TestClock clock;

    private TestFlag flag;
    private User user;
    private AccountCall browser;

    @BeforeAll
    static void connect() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @BeforeEach
    void askForTheDeletion() throws Exception {
        flag = TestFlag.on(Features.ACCOUNT_DELETION);
        user = users.add();
        browser = AccountCall.withAnOpenVault(user);
        answerOf(202, browser.delete(browser.passed(CheckPurpose.DELETE_ACCOUNT)));
    }

    @AfterEach
    void closeTheVaults() {
        flag.close();
        TestPlaces.free(vaults);
    }

    @Test
    void anOldLoginGetsNoAnswerAndMakesNoRow() throws Exception {
        List<String> states = new ArrayList<>();
        round.runToTheEnd(user.sub, () -> states.add(UnlockUsers.done(this::appState)));

        assertEquals(List.of("CLOSING"), states, "the user is there until Keycloak confirmed");
        assertEquals(List.of("LOGIN RUNNING"), user.texts(ClosingAccount.TASK));
        for (String path : List.of("/api/vault", ChangesCall.PATH, AccountCall.ACCOUNT)) {
            assertRefused(401, "login_required", browser.browser().get(path));
        }
        assertRefused(401, "login_required", postBy(browser.browser(), "{}"));
        assertRefused(401, "login_required", browser.delete());
        assertRefused(401, "login_required", browser.cancel());
        assertEquals("ANONYMOUS", appState());
        assertRefused(401, "login_required", postBy(browser.browser(), "{}"));

        assertEquals(ONLY_THE_TASK, UserRows.tablesWith(user.sub));
    }

    @Test
    void theBrowserLosesTheOldLogin() throws Exception {
        round.runToTheEnd(user.sub, () -> {});

        HttpResponse<String> answer = browser.browser().get("/api/me");

        assertEquals("ANONYMOUS", new JsonObject(answer.body()).getString("appState"));
        assertTrue(
                answer.headers().allValues("Set-Cookie").stream()
                        .anyMatch(cookie ->
                                cookie.startsWith("q_session") && cookie.contains("Max-Age=0")),
                "the login cookie ends");
    }

    /** Keycloak gave the tokens directly before it deleted the login. */
    @Test
    void aLoginThatWasOnItsWayMakesNoRow() throws Exception {
        round.runToTheEnd(user.sub, () -> {});

        TestBrowser late =
                TestBrowser.open().logIn(TestBrowser.person(user.sub, "TEST-late-sid"), "");

        assertEquals("ANONYMOUS", late.me().getString("appState"));
        assertRefused(401, "login_required", postBy(late, "{}"));
        assertEquals(ONLY_THE_TASK, UserRows.tablesWith(user.sub));
    }

    @Test
    void afterTheWaitNothingNamesThePerson() throws Exception {
        String logId = users.users.asUser(user.sub, DeletedAccountLoginTest::logId);
        User other = users.add();
        List<StoredRow> before = AllRows.of(users.connection, other.sub);

        List<JsonObject> lines =
                LogLines.of(() -> {
                    round.runToTheEnd(user.sub, () -> {});
                    round.runToTheEnd(user.sub, () -> {});
                    clock.skip(Duration.ofMinutes(10));
                    round.runToTheEnd(user.sub, () -> {});
                });

        assertEquals(Set.of(), UserRows.tablesWith(user.sub));
        assertEquals(Set.of("audit.access_log"), UserRows.tablesWith(logId));
        List<String> log = AllRows.actionsOf(logId);
        assertEquals("ACCOUNT_DELETED", log.getLast());
        assertEquals(1, log.stream().filter("ACCOUNT_DELETED"::equals).count());
        assertFalse(lines.toString().contains(user.sub), lines::toString);
        assertFalse(lines.toString().contains(logId), lines::toString);
        assertFalse(lines.toString().contains("_failed"), lines::toString);
        assertEquals("", StoredRow.changes(before, AllRows.of(users.connection, other.sub)));
        assertEquals("LOCKED", other.browser.browser().me().getString("appState"));
    }

    private static String logId(Tx tx) {
        return tx.one(
                        "SELECT log_user_id::text FROM vault.app_user",
                        _ -> {},
                        row -> row.getString(1))
                .orElseThrow();
    }

    private String appState() throws Exception {
        return browser.browser().me().getString("appState");
    }
}
