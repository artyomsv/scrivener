package docvault.service.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.accesslog.AccessLog;
import docvault.service.accesslog.FullAccessLog;
import docvault.service.accesslog.WorkingAccessLog;
import docvault.service.session.dao.SessionKeyDao;
import docvault.service.session.dao.VaultSessionDao;
import docvault.service.vault.dao.VaultRef;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The key leaves the memory with the last session, and not later with the sweep (L04). */
@Covers({"FR-06", "NFR-02"})
class VaultLockDropTest {

    private final TestMemory memory = new TestMemory(8);

    @AfterEach
    void close() {
        memory.close();
    }

    @Test
    void theEndOfTheTimeDropsTheVault() {
        VaultRef vault = memory.open();
        memory.endSessions(vault);

        lockOf(vault, WorkingAccessLog.make()).endTimedOut(new SessionOwner(memory.userOf(vault)));

        assertFalse(memory.isOpen(vault.id()));
    }

    /**
     * The vault was open through the old session of the browser. The failed unlock has ended that
     * one and has made a new one.
     */
    @Test
    void aFailedUnlockDropsTheVaultThatWasAlreadyOpen() {
        VaultRef vault = memory.open();
        String user = memory.userOf(vault);
        memory.deleteSessions(vault);
        SessionName failed = memory.addSession(user, TestMemory.IDLE);

        lockOf(vault, WorkingAccessLog.make()).endFailed(failed, vault.id());

        assertFalse(memory.isOpen(vault.id()));
        assertEquals(List.of(), SessionRow.of(memory.users, user));
        List<String> log = SessionLog.of(memory.users, user);
        assertEquals(1, log.size());
        assertTrue(log.getFirst().startsWith("VAULT_LOCKED UNLOCK_FAILED "));
    }

    @Test
    void aFailedUnlockLeavesTheOtherBrowserAsItWas() {
        VaultRef vault = memory.open();
        String user = memory.userOf(vault);
        SessionName failed = memory.addSession(user, TestMemory.IDLE);

        lockOf(vault, WorkingAccessLog.make()).endFailed(failed, vault.id());

        assertTrue(memory.isOpen(vault.id()));
        assertEquals(1, SessionRow.of(memory.users, user).size());
    }

    /** The row did not exist, or its end failed too. In both cases nobody has its cookie. */
    @Test
    void theVaultIsDroppedAlsoWhenTheEndOfTheSessionFails() {
        VaultRef vault = memory.open();
        SessionName failed = memory.addSession(memory.userOf(vault), TestMemory.IDLE);
        memory.endSessions(vault);
        VaultLock lock = lockOf(vault, FullAccessLog.make());

        assertThrows(IllegalStateException.class, () -> lock.endFailed(failed, vault.id()));

        assertFalse(memory.isOpen(vault.id()));
    }

    /**
     * Two locks at the same moment: the first one waits in its own thread for the end of a use, and
     * the second one has already found the vault in the list. It must not queue behind the first.
     */
    @Test
    void aSecondLockDoesNotWaitBehindTheFirst() throws Exception {
        VaultRef vault = memory.open();
        ReentrantReadWriteLock uses = TestMemory.lockOf(memory.objectOf(vault));
        BlockedUse<Integer> running =
                new BlockedUse<>(memory.vaults, vault.id(), (tx, ref, open) -> open.epoch());
        CompletableFuture<Void> first =
                start(() -> {
                    uses.writeLock().lock();
                    try {
                        assertTrue(uses.isWriteLockedByCurrentThread());
                    } finally {
                        uses.writeLock().unlock();
                    }
                });
        TestMemory.until(uses::hasQueuedThreads);
        memory.deleteSessions(vault);

        CompletableFuture<Void> second = start(() -> memory.vaults.dropWithoutSession(vault.id()));

        try {
            second.get(VaultPlaces.MOST_WAIT.toSeconds(), TimeUnit.SECONDS);
            assertFalse(memory.isOpen(vault.id()));
        } finally {
            running.end();
        }
        first.join();
    }

    private VaultLock lockOf(VaultRef vault, AccessLog log) {
        return new VaultLock(
                memory.sqlOf(memory.userOf(vault)),
                new VaultSessionDao(),
                memory.vaults,
                log,
                new SessionKeyDao(),
                event -> {});
    }

    private static CompletableFuture<Void> start(Runnable work) {
        return CompletableFuture.runAsync(work, task -> Thread.ofVirtual().start(task));
    }
}
