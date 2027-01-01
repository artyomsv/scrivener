package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.deletion.TestLoginDeletion;
import docvault.service.ops.Features;
import docvault.service.ops.TestFlag;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import jakarta.inject.Inject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import javax.net.ssl.SSLContext;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * The end of a deletion of an account at the real Keycloak (docs/spec/09, section 11.1). The realm
 * and the right of the client are those of the template. What each answer means is in
 * LoginDeletionTest.
 */
@QuarkusTest
@WithTestResource(TestKeycloak.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-16", "NFR-55"})
class KeycloakDeletedLoginTest {

    private static final String PROBE = "/api/test/login";
    private static final String DATA = "/api/test-needs/login";

    private static final Set<String> SECRETS = ConcurrentHashMap.newKeySet();

    private final HeldOutput output = new HeldOutput();

    @Inject TestLoginDeletion logins;
    @Inject LoginService service;

    /** TestKeycloak sets it. It changes who answers at the address of Keycloak. */
    Consumer<String> wayToKeycloak;

    @BeforeEach
    void start() throws Exception {
        SECRETS.addAll(List.of(config(TestKeycloak.PASSWORD), config(TestKeycloak.KEY)));
        for (String client : List.of("docvault.login", "docvault.accounts")) {
            SECRETS.add(Files.readString(Path.of(config(client + ".secret-file"))));
        }
        output.start();
    }

    @AfterEach
    void noSecretIsInTheOutput() {
        wayToKeycloak.accept(TestKeycloak.OPEN);
        // Else a red test leaves the fault to the next one for some seconds.
        service.hasAnswered();
        output.endWithout(SECRETS);
    }

    @Test
    void aDeletedPersonCannotLogInAndAnotherOneCan() throws Exception {
        KeycloakBrowser browser = logIn("TEST-user-24");
        KeycloakBrowser other = logIn("TEST-user-25");
        String sub = sub(browser);

        assertEquals("gone", logins.delete(sub));

        assertFalse(
                KeycloakBrowser.afterThePassword("TEST-user-24", SECRETS).asksFor("otp"),
                "Keycloak does not take the password any more");
        assertEquals("gone", logins.delete(sub), "the step can run twice");
        Thread.sleep(TestKeycloak.TOKEN_LIFE.plusSeconds(1));
        assertEquals(401, browser.get(DATA).statusCode(), "the running login has ended too");
        assertEquals(200, other.get(DATA).statusCode());
        assertTrue(
                KeycloakBrowser.afterThePassword("TEST-user-25", SECRETS).asksFor("otp"),
                "Keycloak still takes the password of the other one");
    }

    /** The silent server costs 10 seconds. Without this limit the test would never end. */
    @Test
    @Timeout(120)
    void whileKeycloakIsAwayTheLoginStaysAndGoesLater() throws Exception {
        String sub = sub(logIn("TEST-user-26"));

        assertEquals(
                List.of("unreachable", "other", "unreachable"),
                List.of(
                        deleteWhile(TestKeycloak.CLOSED, sub),
                        deleteWhile(TestKeycloak.WRONG, sub),
                        deleteWhile(TestKeycloak.SILENT, sub)));

        wayToKeycloak.accept(TestKeycloak.OPEN);
        assertCanLogIn("TEST-user-26");
        assertEquals("gone", logins.delete(sub));
    }

    /** Keycloak has given the token, and goes away before the next question. */
    @Test
    void whenKeycloakGoesAwayBeforeTheDeletionTheLoginStays() throws Exception {
        String sub = sub(logIn("TEST-user-28"));

        assertEquals(
                List.of("unreachable", "other"),
                List.of(
                        deleteWhenItGoes(TestKeycloak.CLOSED, sub, 2),
                        deleteWhenItGoes(TestKeycloak.WRONG, sub, 2)));

        assertCanLogIn("TEST-user-28");
    }

    /** The question for the right and the second deletion get no answer. */
    @Test
    void whenKeycloakGoesAwayBeforeTheProofNobodySaysGone() throws Exception {
        String sub = sub(logIn("TEST-user-29"));
        assertEquals("gone", logins.delete(sub));

        assertEquals(
                List.of("unreachable", "unreachable"),
                List.of(
                        deleteWhenItGoes(TestKeycloak.CLOSED, sub, 3),
                        deleteWhenItGoes(TestKeycloak.CLOSED, sub, 4)));

        assertEquals("gone", logins.delete(sub));
    }

    @Test
    void aWrongSecretAndAWrongCertificateDeleteNothing() throws Exception {
        String sub = sub(logIn("TEST-user-27"));

        assertEquals("client_refused", logins.deleteWithSecret(sub, "TEST-wrong-secret"));
        assertEquals("tls", logins.deleteWithoutOurCa(sub, SSLContext.getDefault()));
        assertEquals("tls", logins.deleteAtAnotherName(sub));

        assertCanLogIn("TEST-user-27");
    }

    /** With a test request that is no DELETE, this was "gone". */
    @Test
    void whenOnlyTheMethodDeleteIsBlockedTheLoginStaysAndTheTaskWaits() throws Exception {
        String sub = sub(logIn("TEST-user-32"));

        assertEquals("right_missing", logins.deleteWhereDeleteIsBlocked(sub));

        assertCanLogIn("TEST-user-32");
        assertEquals("gone", logins.delete(sub));
    }

    /**
     * The realm of the template has the scope. ci/test-keycloak-update.sh has a realm without it.
     * The end of this test looks for the token in the output.
     */
    @Test
    void theScopeIsThereAndKeycloakAwaySaysNothingAboutIt() throws Exception {
        logIn("TEST-user-33");

        try (TestFlag _ = TestFlag.on(Features.ACCOUNT_DELETION)) {
            assertEquals("", logins.checkScope());

            wayToKeycloak.accept(TestKeycloak.CLOSED);
            String line = logins.checkScope();
            assertTrue(line.contains("\"accounts_scope_not_checked\""));
            assertTrue(line.contains("\"unreachable\""));
            assertFalse(line.contains("accounts_scope_missing"));
        }
        assertEquals("", logins.checkScope(), "while the flag is off it asks nothing");
    }

    private String deleteWhile(String away, String sub) {
        wayToKeycloak.accept(away);
        return logins.delete(sub);
    }

    /** Afterwards Keycloak is there again. */
    private String deleteWhenItGoes(String away, String sub, int question) {
        try {
            return logins.deleteWithChange(sub, question, () -> wayToKeycloak.accept(away));
        } finally {
            wayToKeycloak.accept(TestKeycloak.OPEN);
        }
    }

    private static void assertCanLogIn(String name) throws Exception {
        assertTrue(KeycloakBrowser.afterThePassword(name, SECRETS).asksFor("otp"));
    }

    private static String sub(KeycloakBrowser browser) throws Exception {
        return new JsonArray(TestBrowser.okay(browser.get(PROBE))).getString(0);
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
