package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.OneConnection;
import docvault.service.db.PoolSettings;
import docvault.service.db.UserRows;
import docvault.service.deletion.AccountRound;
import docvault.service.log.LogLines;
import docvault.service.log.SeenLines;
import docvault.service.storage.TestStorage;
import docvault.service.web.TestClock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The steps LOGIN and LISTED of a deleted account with the real Keycloak (docs/spec/02, section
 * 14.2). The persons have no vault, so the entry in the delete list holds their user ID.
 */
@QuarkusTest
@WithTestResource(TestKeycloak.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-16", "NFR-55"})
class KeycloakDeletedAccountTest {

    private static final String PROBE = "/api/test/login";

    /** All that the person can ask for is done, and the keys of the vault are gone. */
    private static final String TASK =
            """
            INSERT INTO vault.deletion_task (id, sub, target_type, step, state)
            SELECT gen_random_uuid(), sub, 'ACCOUNT', 'KEYS', 'RUNNING' FROM vault.app_user
            """;

    private static final String STATE =
            "SELECT id || ' ' || step || ' ' || state FROM vault.deletion_task";

    private static final Set<String> SECRETS = ConcurrentHashMap.newKeySet();

    private final OneConnection connection = new OneConnection();

    @Inject AccountRound round;
    @Inject TestStorage storage;
    @Inject TestClock clock;
    @Inject LoginService service;

    /** TestKeycloak sets it. It changes who answers at the address of Keycloak. */
    Consumer<String> wayToKeycloak;

    @AfterEach
    void openTheWay() {
        wayToKeycloak.accept(TestKeycloak.OPEN);
        // Else a red test leaves the fault to the next one for some seconds.
        service.hasAnswered();
        connection.close();
    }

    @Test
    void theDeletedPersonCannotLogInAndAnotherOneCan() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-35");
        KeycloakBrowser other = logIn("TEST-user-36");
        String sub = startDeletion(browser);
        KeycloakBrowser withOldCookies = browser.copy();
        assertEquals("NO_VAULT", appState(other));

        round.runToTheEnd(sub);

        assertEquals("LOGIN RUNNING", stepOf(sub));
        assertEquals("ANONYMOUS", appState(browser));
        assertFalse(
                KeycloakBrowser.afterThePassword("TEST-user-35", SECRETS).asksFor("otp"),
                "Keycloak does not take the password any more");
        assertEquals("NO_VAULT", appState(other));
        assertTrue(KeycloakBrowser.afterThePassword("TEST-user-36", SECRETS).asksFor("otp"));

        round.runToTheEnd(sub);
        clock.skip(Duration.ofMinutes(10));
        round.runToTheEnd(sub);
        // No task stops it now. Its token has ended, and Keycloak gives it no new one.
        Thread.sleep(TestKeycloak.TOKEN_LIFE.plusSeconds(1));
        assertEquals("ANONYMOUS", appState(withOldCookies));
        assertEquals(Set.of(), UserRows.tablesWith(sub));
    }

    @Test
    void whileKeycloakIsAwayTheTaskWaitsAndThenItEnds() throws Exception {
        String sub = startDeletion(logIn("TEST-user-37"));
        wayToKeycloak.accept(TestKeycloak.CLOSED);

        List<JsonObject> lines = LogLines.of(() -> round.runToTheEnd(sub));

        String text = lines.toString();
        assertTrue(text.contains("\"account_login_not_deleted\""), text);
        assertTrue(text.contains("\"deletion_run_failed\""), text);
        assertTrue(text.contains("\"unreachable\""), text);
        assertFalse(text.contains(sub), text);
        assertEquals("ROWS RUNNING", stepOf(sub));
        assertEquals(Set.of("vault.app_user", "vault.deletion_task"), UserRows.tablesWith(sub));
        assertEquals(
                sub, new JsonObject(storage.deleted.entries.get(taskOf(sub))).getString("sub"));

        wayToKeycloak.accept(TestKeycloak.OPEN);
        assertTrue(KeycloakBrowser.afterThePassword("TEST-user-37", SECRETS).asksFor("otp"));
        round.runToTheEnd(sub);
        assertEquals("LOGIN RUNNING", stepOf(sub));
        assertEquals(Set.of("vault.deletion_task"), UserRows.tablesWith(sub));
    }

    /** Keycloak gave the code, and the login goes before the app takes it. */
    @Test
    void aLoginOnItsWayFindsNoAccount() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-38");
        String sub = startDeletion(browser);
        browser.forgetTheApp();
        browser.atTheCallback(() -> round.runToTheEnd(sub));

        SeenLines log = SeenLines.start();
        try {
            browser.open("/api/auth/login");
        } finally {
            log.end();
        }

        assertEquals("[code_refused]", log.codesOf("login_refused").toString());

        assertEquals("LOGIN RUNNING", stepOf(sub));
        assertEquals("ANONYMOUS", appState(browser));
        assertEquals(Set.of("vault.deletion_task"), UserRows.tablesWith(sub));
    }

    /** The first call makes the user. Gives the user ID. */
    private String startDeletion(KeycloakBrowser browser) throws Exception {
        assertEquals("NO_VAULT", appState(browser));
        String sub = new JsonArray(TestBrowser.okay(browser.get(PROBE))).getString(0);
        int tasks = connection.asUser(sub, tx -> tx.update(TASK, _ -> {}));
        assertEquals(1, tasks);
        return sub;
    }

    private UUID taskOf(String sub) {
        return UUID.fromString(taskRow(sub)[0]);
    }

    private String stepOf(String sub) {
        return taskRow(sub)[1];
    }

    private String[] taskRow(String sub) {
        return connection
                .asUser(sub, tx -> tx.one(STATE, _ -> {}, row -> row.getString(1)))
                .orElseThrow()
                .split(" ", 2);
    }

    private static String appState(KeycloakBrowser browser) throws Exception {
        return new JsonObject(TestBrowser.okay(browser.get("/api/me"))).getString("appState");
    }

    private static KeycloakBrowser logIn(String name) throws Exception {
        KeycloakBrowser browser = KeycloakBrowser.atTheSecondFactor(name, SECRETS);
        String code =
                OneTimeCode.of(
                        ConfigProvider.getConfig().getValue(TestKeycloak.KEY, String.class), 0);
        assertTrue(browser.send(Map.of("otp", code)), "both factors open the app");
        return browser;
    }
}
