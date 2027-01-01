package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * T-SES-11: a server may close a connection that waits, also in the moment of the next request. So
 * no request to Keycloak may use a connection of before (docs/spec/01, section 12). Without this
 * rule, a login with both right factors sometimes ended on the start page without a login.
 */
@QuarkusTest
@WithTestResource(TestKeycloak.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-01", "NFR-11"})
class KeycloakConnectionTest {

    private static final String LOGIN = "/api/auth/login";
    private static final String NEEDS_LOGIN = "/api/test-needs/login";

    private static final Set<String> SECRETS = ConcurrentHashMap.newKeySet();

    private final HeldOutput output = new HeldOutput();

    @Inject LoginService service;

    /** TestKeycloak sets it. It changes who answers at the address of Keycloak. */
    Consumer<String> wayToKeycloak;

    @BeforeEach
    void start() {
        SECRETS.addAll(List.of(config(TestKeycloak.PASSWORD), config(TestKeycloak.KEY)));
        output.start();
    }

    @AfterEach
    void noSecretIsInTheOutput() {
        wayToKeycloak.accept(TestKeycloak.OPEN);
        // Else a red test leaves the fault to the next one for some seconds.
        service.hasAnswered();
        output.endWithout(SECRETS);
    }

    /** The first login was just before, so Quarkus could have kept its connection. */
    @Test
    void aLoginNeedsNoConnectionOfBefore() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-30");
        browser.forgetTheLoginAtTheApp();
        // Here and not earlier: the browser has connections to Keycloak too.
        browser.atTheCallback(() -> wayToKeycloak.accept(TestKeycloak.KEPT_ENDS));

        boolean isAtTheStartPage = browser.open(LOGIN);

        assertTrue(isAtTheStartPage, "the way ends at the start page and not with a reason");
        assertEquals(200, browser.get(NEEDS_LOGIN).statusCode(), "the person is logged in");
    }

    @Test
    void aRenewalNeedsNoConnectionOfBefore() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-31");
        Thread.sleep(TestKeycloak.TOKEN_LIFE.plusSeconds(1));
        wayToKeycloak.accept(TestKeycloak.KEPT_ENDS);

        assertEquals(200, browser.get(NEEDS_LOGIN).statusCode(), "the token is renewed");
    }

    private static KeycloakBrowser logIn(String name) throws Exception {
        KeycloakBrowser browser = KeycloakBrowser.atTheSecondFactor(name, SECRETS);
        String code = OneTimeCode.of(config(TestKeycloak.KEY), 0);
        SECRETS.add(code);
        assertTrue(browser.send(Map.of("otp", code)), "both factors open the app");
        return browser;
    }

    private static String config(String name) {
        return ConfigProvider.getConfig().getValue(name, String.class);
    }
}
