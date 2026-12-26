package docvault.service.session;

import static docvault.service.session.RequestSessionTest.activate;
import static docvault.service.session.RequestSessionTest.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.vault.dao.TestVaults;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.Base64;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The second wall behind the filter: the class itself refuses each other session. The vault is open
 * in memory in each case, so only the look at the session can refuse.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-06", "NFR-14"})
class RequestVaultTest {

    private static final Duration FRESH = Duration.ofMinutes(1);

    private static TestVaults users;

    @Inject OpenVaults vaults;

    private String user;
    private SessionCall browser;
    private String cookie;

    @BeforeAll
    static void connect() {
        users = new TestVaults();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @BeforeEach
    void openTheVault() throws Exception {
        user = users.add();
        activate(users, user);
        browser = SessionCall.of(user, FRESH);
        cookie = browser.startAndKeep();
        assertWorks();
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @Test
    void aRequestWithoutASessionIsRefused() throws Exception {
        browser.keep("");
        assertLocked(browser);

        browser.keep(Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]));
        assertLocked(browser);

        browser.keep(cookie);
        assertWorks();
    }

    @Test
    void theSessionOfAnotherLoginIsRefused() throws Exception {
        SessionCall other = SessionCall.of(user, FRESH);
        assertLocked(other);

        other.keep(cookie);
        assertLocked(other);

        assertWorks();
    }

    /** B has an open vault too, but sends the cookie of A. */
    @Test
    void theSessionOfAnotherUserIsRefused() throws Exception {
        String b = users.add();
        activate(users, b);
        SessionCall browserOfB = SessionCall.of(b, FRESH);
        browserOfB.startAndKeep();
        assertEquals(vaultOf(b), SessionCall.okay(browserOfB.get(RequestVaultProbe.PATH)));

        browserOfB.keep(cookie);
        assertLocked(browserOfB);

        assertWorks();
    }

    private void assertWorks() throws Exception {
        assertEquals(vaultOf(user), SessionCall.okay(browser.get(RequestVaultProbe.PATH)));
    }

    private static void assertLocked(SessionCall other) throws Exception {
        assertRefused(423, "vault_locked", other.get(RequestVaultProbe.PATH));
    }

    private static String vaultOf(String sub) {
        return users.load(sub).id().value().toString();
    }
}
