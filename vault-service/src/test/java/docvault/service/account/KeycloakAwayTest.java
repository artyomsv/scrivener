package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.web.TestClock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-SES-11: a person logs in while Keycloak is away (docs/spec/01, section 12). The browser must
 * end on a page with the reason. The end of a token without Keycloak is in KeycloakLoginTest.
 */
@QuarkusTest
@WithTestResource(TestKeycloak.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-01", "NFR-11"})
class KeycloakAwayTest {

    private static final String LOGIN = "/api/auth/login";
    private static final String ME = "/api/me";

    /** So long a fault counts without a new question (docs/spec/01, section 12). */
    private static final Duration PAUSE = Duration.ofSeconds(5);

    private static final int MANY = 100;

    private static final Set<String> SECRETS = ConcurrentHashMap.newKeySet();

    private final HeldOutput output = new HeldOutput();

    @Inject TestClock clock;
    @Inject LoginService service;

    /** TestKeycloak sets it. It changes who answers at the address of Keycloak. */
    Consumer<String> wayToKeycloak;

    @BeforeEach
    void start() {
        // So a fault is as old as the test says.
        clock.stop();
        output.start();
    }

    @AfterEach
    void noSecretIsInTheOutput() {
        clock.start();
        wayToKeycloak.accept(TestKeycloak.OPEN);
        // Else a red test leaves the fault to the next one for some seconds.
        service.hasAnswered();
        String text = output.end();

        assertEquals(0, HeldOutput.secretsIn(text, SECRETS), "no code and no cookie is there");
        System.out.print(text);
    }

    @ParameterizedTest
    @ValueSource(strings = {TestKeycloak.CLOSED, TestKeycloak.WRONG, TestKeycloak.SILENT})
    void theLoginEndsOnTheWelcomePageWithTheReason(String away) throws Exception {
        KeycloakBrowser browser = newBrowser();
        wayToKeycloak.accept(away);

        assertFalse(browser.open(LOGIN));

        assertEquals("/welcome", browser.place());
        assertReason(browser);
        // The person presses "Log in" once more: again a page, and one step only.
        HttpResponse<String> again = browser.get(LOGIN);
        assertEquals(302, again.statusCode());
        assertEquals("/welcome", again.headers().firstValue("Location").orElse(""));

        wayToKeycloak.accept(TestKeycloak.OPEN);
        assertTheReasonGoesAfterThePause(browser);
        assertFalse(browser.open(LOGIN));
        assertTrue(browser.asksFor("password"), "the login works again");
    }

    /** Keycloak is well, so many logins must not make the reason appear for all people. */
    @Test
    void manyLoginsAtTheSameTimeAllReachKeycloak() throws Exception {
        KeycloakBrowser browser = newBrowser();
        CyclicBarrier start = new CyclicBarrier(MANY);
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<HttpResponse<String>>> answers = new ArrayList<>();
            for (int login = 0; login < MANY; login++) {
                answers.add(
                        threads.submit(() -> {
                            start.await();
                            return browser.copy().get(LOGIN);
                        }));
            }
            for (Future<HttpResponse<String>> answer : answers) {
                String target = answer.get().headers().firstValue("Location").orElse("");
                assertTrue(target.startsWith(config("docvault.login.url")), "it is Keycloak");
            }
        }
        assertEquals(200, browser.get(ME).statusCode());
    }

    /** The person fills the form, and then Keycloak goes away. */
    @ParameterizedTest
    @CsvSource({"closed, TEST-user-9", "wrong, TEST-user-10", "silent, TEST-user-11"})
    void theCallbackEndsOnTheWelcomePageWithTheReason(String away, String name) throws Exception {
        KeycloakBrowser browser = KeycloakBrowser.atTheSecondFactor(name, SECRETS);
        browser.atTheCallback(() -> wayToKeycloak.accept(away));
        String code = OneTimeCode.of(config(TestKeycloak.KEY), 0);
        SECRETS.add(code);

        boolean isAtTheStartPage = browser.send(Map.of("otp", code));

        assertEquals("/welcome", browser.place());
        assertFalse(isAtTheStartPage);
        assertReason(browser);

        wayToKeycloak.accept(TestKeycloak.OPEN);
        browser.atTheCallback(() -> {});
        assertTheReasonGoesAfterThePause(browser);
        assertTrue(browser.open(LOGIN), "Keycloak still knows the person");
        assertEquals(200, browser.get(ME).statusCode());
    }

    private static KeycloakBrowser newBrowser() {
        Path certificate = Path.of(config("docvault.tls.certificate"));
        return new KeycloakBrowser(TestCertificate.clientFor(certificate), SECRETS);
    }

    /** The welcome page asks this path, and shows the reason. */
    private static void assertReason(KeycloakBrowser browser) throws Exception {
        HttpResponse<String> answer = browser.getAsScript(ME);
        assertEquals(503, answer.statusCode());
        assertEquals("login_service_unavailable", new JsonObject(answer.body()).getString("code"));
    }

    /** What "Try again" does. Keycloak is back, but nobody asks it before the end of the pause. */
    private void assertTheReasonGoesAfterThePause(KeycloakBrowser browser) throws Exception {
        clock.move(PAUSE.minusNanos(1));
        assertReason(browser);
        clock.move(Duration.ofNanos(1));
        assertEquals(200, browser.getAsScript(ME).statusCode());
    }

    private static String config(String name) {
        return ConfigProvider.getConfig().getValue(name, String.class);
    }
}
