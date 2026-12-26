package docvault.service.session;

import static docvault.service.session.RequestSessionTest.OPEN;
import static docvault.service.session.RequestSessionTest.activate;
import static docvault.service.session.RequestSessionTest.assertRefused;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.db.SessionRows;
import docvault.service.ops.TestCertificate;
import docvault.service.vault.dao.TestVaults;
import docvault.service.web.ChangesCall;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Set;

/** Each end of a vault session comes to the other browser of the user, and to nobody else. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-06", "NFR-17"})
class SessionChangesTest {

    private static final Duration FRESH = Duration.ofMinutes(1);

    private static TestVaults users;

    @Inject OpenVaults vaults;
    @Inject SessionSweep sweep;

    private String a;
    private SessionCall desktop;
    private String cookie;
    private ChangesCall phone;

    /** The one item that each test waits for. */
    private List<String> session;

    @BeforeAll
    static void connect() {
        users = new TestVaults();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @BeforeEach
    void openTheVaultOnTheDesktop() throws Exception {
        a = users.add();
        activate(users, a);
        desktop = SessionCall.of(a, FRESH);
        phone = startedBy(SessionCall.of(a, FRESH));
        cookie = desktop.startAndKeep();
        session = List.of("vault_session " + SessionRow.of(users, a).getFirst().id());
        assertEquals(session, phone.nextItems());
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @Test
    void lockEverywhere() throws Exception {
        assertEquals(204, desktop.lock("ALL").statusCode());
        assertEquals(session, phone.nextItems());
    }

    @Test
    void theLogout() throws Exception {
        assertEquals(302, desktop.get("/api/auth/logout").statusCode());
        assertEquals(session, phone.nextItems());
    }

    @Test
    void theSweepAfterTheIdleTime() throws Exception {
        SessionRows.set(a, "idle_ends_at = now()");
        sweep.round();
        assertEquals(session, phone.nextItems());
    }

    @Test
    void theCookieWithAnotherLoginOfTheSameUser() throws Exception {
        SessionCall newLogin = SessionCall.of(a, FRESH);
        newLogin.keep(cookie);
        assertRefused(423, "vault_locked", newLogin.get(OPEN));
        assertEquals(session, phone.nextItems());
    }

    /**
     * B polls with the cookie while the session of A is still valid. The poll only reads, so the
     * session stays, and B sees nothing of it.
     */
    @Test
    void thePollWithTheValidCookieOfAnotherUser() throws Exception {
        String b = users.add();
        activate(users, b);
        SessionCall browserOfB = SessionCall.of(b, FRESH);
        ChangesCall pollOfB = startedBy(browserOfB);
        browserOfB.keep(cookie);
        JsonObject answer = pollOfB.next();
        assertEquals(Set.of("cursor", "reset", "appState", "items"), answer.fieldNames());
        assertEquals(false, answer.getBoolean("reset"));
        assertEquals("LOCKED", answer.getString("appState"));
        assertEquals(List.of(), ChangesCall.itemsOf(answer));
        assertEquals(List.of(), phone.nextItems());
        SessionCall.okay(desktop.get(OPEN));
    }

    /** B sends the cookie. A hears of the end, and B hears nothing. */
    @Test
    void theCookieWithTheLoginOfAnotherUser() throws Exception {
        String b = users.add();
        activate(users, b);
        SessionCall browserOfB = SessionCall.of(b, FRESH);
        ChangesCall pollOfB = startedBy(browserOfB);
        browserOfB.keep(cookie);
        assertRefused(423, "vault_locked", browserOfB.get(OPEN));
        assertEquals(session, phone.nextItems());
        assertEquals(List.of(), pollOfB.nextItems());
    }

    private static ChangesCall startedBy(SessionCall browser) throws Exception {
        return ChangesCall.startedBy(path -> browser.get(path));
    }
}
