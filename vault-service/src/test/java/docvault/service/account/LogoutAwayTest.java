package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.PoolSettings;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-SES-11: a person logs out while Keycloak is away (docs/spec/01, section 12.1). Our side must
 * end the login all the same. No message of an assertion holds an address, because the one of a
 * logout holds a token.
 */
@QuarkusTest
@WithTestResource(TestKeycloak.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-01", "NFR-11"})
class LogoutAwayTest {

    private static final String LOGOUT = "/api/auth/logout";
    private static final String NEEDS_LOGIN = "/api/test-needs/login";

    /** SessionProbe opens a vault without a key. */
    private static final String SESSION = "/api/test-needs/session";

    private static final Set<String> SECRETS = ConcurrentHashMap.newKeySet();

    private final HeldOutput output = new HeldOutput();

    @Inject LoginEvents events;
    @Inject LoginService service;
    @Inject OpenVaults vaults;

    /** TestKeycloak sets it. It changes who answers at the address of Keycloak. */
    Consumer<String> wayToKeycloak;

    @BeforeEach
    void start() {
        events.clear();
        output.start();
    }

    @AfterEach
    void noSecretIsInTheOutput() {
        wayToKeycloak.accept(TestKeycloak.OPEN);
        // Else the next login gets the reason of this test for some seconds.
        service.hasAnswered();
        String text = output.end();

        assertEquals(0, HeldOutput.secretsIn(text, SECRETS), "no token and no cookie is there");
        System.out.print(text);
    }

    @ParameterizedTest
    @CsvSource({"TEST-user-12, false", "TEST-user-13, true"})
    void theLogoutWorksWithoutKeycloak(String name, boolean hasEnded) throws Exception {
        KeycloakBrowser browser = logIn(name);
        assertEquals(200, browser.get(NEEDS_LOGIN).statusCode());
        if (hasEnded) {
            Thread.sleep(TestKeycloak.TOKEN_LIFE.plusSeconds(1));
        }
        wayToKeycloak.accept(TestKeycloak.CLOSED);

        HttpResponse<String> logout = browser.get(LOGOUT);

        int after = browser.get(NEEDS_LOGIN).statusCode();
        assertAll(
                () -> assertEquals(1, events.ended().size(), "the vault sessions end"),
                () -> assertEquals(401, after, "the login cookie is deleted"),
                () -> assertTrue(deletesTheVaultCookie(logout), "the vault cookie is deleted"),
                () -> assertEquals("302 /welcome", endOf(logout)),
                () -> assertEquals(503, browser.get("/api/me").statusCode(), "the reason"));
    }

    /**
     * The login at Keycloak stays open, so the next one has the same "sid" and needs no password. A
     * service that has not reached Keycloak since its start does not know the person at the logout,
     * and the row stays. Here the login cookie is missing, which is the same for our code.
     */
    @ParameterizedTest
    @CsvSource({"TEST-user-14, true", "TEST-user-15, false"})
    void theNextLoginFindsALockedVault(String name, boolean isKnown) throws Exception {
        KeycloakBrowser browser = logIn(name);
        assertEquals(200, browser.get("/api/me").statusCode());
        List<Object> before = loginOf(browser);
        String sub = (String) before.getFirst();
        try (TestUsers users = new TestUsers();
                OneConnection connection = new OneConnection()) {
            users.addVault(sub, "ACTIVE");
            String vault = SESSION + "/" + ask(connection, sub, "SELECT id FROM vault.vault");
            assertEquals(200, browser.post(SESSION).statusCode());
            assertEquals(200, browser.get(vault).statusCode());
            if (!isKnown) {
                browser.forgetTheLoginAtTheApp();
            }
            wayToKeycloak.accept(TestKeycloak.CLOSED);

            browser.get(LOGOUT);

            wayToKeycloak.accept(TestKeycloak.OPEN);
            service.hasAnswered();
            assertTrue(browser.open("/api/auth/login"), "no password is needed");
            assertTrue(before.equals(loginOf(browser)), "the same person and the same sid");
            assertEquals(423, browser.get(vault).statusCode());
            assertEquals(
                    isKnown ? "0" : "1",
                    ask(connection, sub, "SELECT count(*) FROM session.vault_session"));
        } finally {
            TestPlaces.free(vaults);
            deleteUser(sub);
        }
    }

    private static KeycloakBrowser logIn(String name) throws Exception {
        KeycloakBrowser browser = KeycloakBrowser.atTheSecondFactor(name, SECRETS);
        String code = OneTimeCode.of(config(TestKeycloak.KEY), 0);
        SECRETS.add(code);
        assertTrue(browser.send(Map.of("otp", code)));
        return browser;
    }

    /** The "sub" and the "sid". */
    private static List<Object> loginOf(KeycloakBrowser browser) throws Exception {
        return new JsonArray(browser.get("/api/test/login").body()).stream().limit(2).toList();
    }

    private static String ask(OneConnection connection, String sub, String question) {
        return connection
                .asUser(sub, tx -> tx.one(question, Binder.NONE, row -> row.getString(1)))
                .orElseThrow();
    }

    /** This person comes from Keycloak, so TestUsers does not know it. */
    private static void deleteUser(String sub) {
        try (OneConnection connection = new OneConnection()) {
            connection.asUser(sub, tx -> tx.update("DELETE FROM vault.vault", Binder.NONE));
            connection.asUser(sub, tx -> tx.update("DELETE FROM vault.app_user", Binder.NONE));
        }
    }

    private static boolean deletesTheVaultCookie(HttpResponse<String> answer) {
        return answer.headers().allValues("Set-Cookie").stream()
                .anyMatch(cookie -> cookie.startsWith("__Host-docvault=;"));
    }

    private static String endOf(HttpResponse<String> answer) {
        String target = answer.headers().firstValue("Location").orElse("");
        String place =
                target.startsWith(config("docvault.login.url")) ? "the dead Keycloak" : target;
        return answer.statusCode() + " " + place;
    }

    private static String config(String name) {
        return ConfigProvider.getConfig().getValue(name, String.class);
    }
}
