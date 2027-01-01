package docvault.service.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.accesslog.FullAccessLog;
import docvault.service.account.Login;
import docvault.service.account.LoginEnded;
import docvault.service.log.LogLines;
import docvault.service.session.dao.SessionKeyDao;
import docvault.service.session.dao.VaultSessionDao;
import docvault.service.vault.dao.VaultRef;
import io.vertx.core.json.JsonObject;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The end of a session and its line in the access log are one transaction. */
@Covers({"FR-06", "NFR-17"})
class VaultLockFaultTest {

    private final TestMemory memory = new TestMemory(8);
    private final List<SessionsEnded> ended = new ArrayList<>();
    private final VaultLock lock =
            new VaultLock(
                    memory.sql(),
                    new VaultSessionDao(),
                    memory.vaults,
                    FullAccessLog.make(),
                    new SessionKeyDao(),
                    ended::add);

    @AfterEach
    void close() {
        memory.close();
    }

    @Test
    void withoutItsLineTheRowStays() {
        VaultRef vault = memory.open();
        String user = memory.userOf(vault);
        memory.endSessions(vault);

        assertThrows(IllegalStateException.class, () -> lock.endTimedOut(new SessionOwner(user)));

        assertEquals(1, SessionRow.of(memory.users, user).size());
    }

    /** The browser needs its cookie for the next try, because the vault is still open. */
    @Test
    void afterAFaultTheBrowserKeepsItsCookie() {
        VaultRef vault = memory.open();
        String user = memory.userOf(vault);
        Login login = new Login(user, "TEST-login", Instant.EPOCH, true, "TEST", "TEST");
        SentCookie sent = new SentCookie();
        SessionName name = SessionName.sentBy(sent.context(), login).orElseThrow();
        memory.addSession(user, name, TestMemory.IDLE);
        VaultLock ofUser =
                new VaultLock(
                        memory.sqlOf(user),
                        new VaultSessionDao(),
                        memory.vaults,
                        FullAccessLog.make(),
                        new SessionKeyDao(),
                        ended::add);

        assertThrows(IllegalStateException.class, () -> ofUser.lockThis(sent.context(), login));
        assertThrows(IllegalStateException.class, () -> ofUser.lockAll(sent.context(), login));

        assertFalse(sent.isAnswered(), "no cookie is deleted");
        // Nobody knows whether the rows are gone, so what ends with them goes: an export plan.
        assertEquals(List.of(new SessionsEnded(user, Optional.empty())), ended);
        assertEquals(2, SessionRow.of(memory.users, user).size());
        assertTrue(memory.isOpen(vault.id()));
    }

    /** The logout goes on, so the fault is only in the log. */
    @Test
    void afterAFaultALogoutLeavesTheSessionAsItWas() {
        VaultRef vault = memory.open();
        String user = memory.userOf(vault);
        String login = SessionRow.of(memory.users, user).getFirst().sid();

        List<JsonObject> lines = LogLines.of(() -> lock.end(new LoginEnded(user, login)));

        assertEquals("session_end_failed", lines.getFirst().getString("event"));
        assertFalse(lines.toString().contains("CANARY-"), "the message is not in the log");
        assertEquals(List.of(new SessionsEnded(user, Optional.of(login))), ended);
        assertEquals(1, SessionRow.of(memory.users, user).size());
        assertTrue(memory.isOpen(vault.id()));
    }
}
