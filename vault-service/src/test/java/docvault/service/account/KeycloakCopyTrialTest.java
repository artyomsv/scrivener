package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;

/** T-SES-11, a trial: each test is red and shows only status codes. */
@QuarkusTest
@WithTestResource(TestKeycloak.class)
@WithTestResource(PoolSettings.class)
@Covers("FR-16")
class KeycloakCopyTrialTest {

    private static final String ACTION = "/api/test/login/fresh";
    private static final Set<String> SECRETS = ConcurrentHashMap.newKeySet();

    /** TestKeycloak sets it. */
    Consumer<String> wayToKeycloak;

    @Test
    void theCopyIsMadeAfterARenewal() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-18");
        Thread.sleep(TestKeycloak.FRESH.plusSeconds(1));
        int refused = browser.get(ACTION).statusCode();
        KeycloakBrowser copy = browser.copy();
        logInAgain(browser);
        Thread.sleep(TestKeycloak.TOKEN_LIFE.plusSeconds(1));
        show(refused, browser, copy);
    }

    @Test
    void theRefreshTokenOfTheCopyWasNeverUsed() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-19");
        KeycloakBrowser copy = browser.copy();
        browser.forgetTheApp();
        Thread.sleep(TestKeycloak.FRESH.plusSeconds(1));
        logInAgain(browser);
        show(0, browser, copy);
    }

    @Test
    void theTokenHasEndedBeforeThePath() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-20");
        KeycloakBrowser copy = browser.copy();
        Thread.sleep(TestKeycloak.FRESH.plusSeconds(1));
        logInAgain(browser);
        show(0, browser, copy);
    }

    private static void show(int refused, KeycloakBrowser browser, KeycloakBrowser copy)
            throws Exception {
        int first = copy.get(ACTION).statusCode();
        int second = copy.get(ACTION).statusCode();
        int own = browser.get(ACTION).statusCode();
        Thread.sleep(Duration.ofSeconds(6));
        int later = browser.get("/api/test-needs/login").statusCode();
        assertEquals(
                "TRIAL",
                "refused %d, copy %d, copy again %d, own %d, own later %d"
                        .formatted(refused, first, second, own, later));
    }

    private static KeycloakBrowser logIn(String name) throws Exception {
        KeycloakBrowser browser = KeycloakBrowser.atTheSecondFactor(name, SECRETS);
        assertTrue(browser.send(Map.of("otp", code(0))), "both factors open the app");
        return browser;
    }

    private static void logInAgain(KeycloakBrowser browser) throws Exception {
        assertFalse(browser.open("/api/auth/login?prompt=login"));
        assertTrue(browser.asksFor("password"), "Keycloak asks for the password");
        assertFalse(browser.send(Map.of("password", config(TestKeycloak.PASSWORD))));
        assertTrue(browser.send(Map.of("otp", code(1))), "the browser is on the start page");
    }

    private static String code(int later) throws Exception {
        return OneTimeCode.of(config(TestKeycloak.KEY), later);
    }

    private static String config(String name) {
        return ConfigProvider.getConfig().getValue(name, String.class);
    }
}
