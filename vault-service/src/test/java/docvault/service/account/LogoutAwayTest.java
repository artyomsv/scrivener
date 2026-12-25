package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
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

    private static final Set<String> SECRETS = ConcurrentHashMap.newKeySet();

    private final HeldOutput output = new HeldOutput();

    @Inject LoginEvents events;
    @Inject LoginService service;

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
        KeycloakBrowser browser = KeycloakBrowser.atTheSecondFactor(name, SECRETS);
        String code = OneTimeCode.of(config(TestKeycloak.KEY), 0);
        SECRETS.add(code);
        assertTrue(browser.send(Map.of("otp", code)));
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
