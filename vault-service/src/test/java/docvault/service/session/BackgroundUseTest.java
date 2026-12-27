package docvault.service.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Background work with an open vault never waits, and it needs a session (docs/spec/01, 11.1). */
@Covers({"NFR-02", "NFR-10"})
class BackgroundUseTest {

    private final TestMemory memory = new TestMemory(8);
    private final BackgroundUse use = new BackgroundUse(memory.vaults);

    @AfterEach
    void close() {
        memory.close();
    }

    private Optional<String> tryUse(VaultId id) {
        return use.tryUse(id, (tx, ref, open) -> "TEST-" + ref.epoch());
    }

    @Test
    void anySessionOfTheVaultPermitsIt() {
        VaultRef vault = memory.open();

        assertEquals(Optional.of("TEST-1"), tryUse(vault.id()));
    }

    @Test
    void withoutASessionItIsRefusedAndTheVaultCloses() {
        VaultRef vault = memory.open();
        memory.endSessions(vault);

        assertLocked(vault.id());
        TestMemory.until(() -> !memory.isOpen(vault.id()));
        assertLocked(vault.id());
    }

    private void assertLocked(VaultId id) {
        Refusal refusal = assertThrows(Refusal.class, () -> tryUse(id));
        assertEquals(ErrorCode.VAULT_LOCKED, refusal.code());
    }

    /** One vault that waits must not stop the work for the others. */
    @Test
    void duringAChangeOfTheKeyItGivesNothingAtOnce() throws Exception {
        VaultRef vault = memory.open();
        ReentrantReadWriteLock lock = TestMemory.lockOf(memory.objectOf(vault));
        Thread change =
                Thread.ofPlatform()
                        .start(() -> {
                            lock.writeLock().lock();
                            try {
                                TimeUnit.SECONDS.sleep(60);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            } finally {
                                lock.writeLock().unlock();
                            }
                        });
        try {
            TestMemory.until(lock::isWriteLocked);
            assertEquals(Optional.empty(), tryUse(vault.id()));
        } finally {
            change.interrupt();
            change.join();
        }
        assertTrue(tryUse(vault.id()).isPresent());
    }

    /** The session has the same end as before. */
    @Test
    void itMakesNoSessionLonger() {
        VaultRef vault = memory.open();
        String ends = "SELECT idle_ends_at FROM session.vault_session";
        Instant before =
                memory.users
                        .asUser(
                                memory.userOf(vault),
                                tx ->
                                        tx.one(
                                                ends,
                                                Binder.NONE,
                                                row -> row.getTimestamp(1).toInstant()))
                        .orElseThrow();

        tryUse(vault.id());

        assertEquals(
                before,
                memory.users
                        .asUser(
                                memory.userOf(vault),
                                tx ->
                                        tx.one(
                                                ends,
                                                Binder.NONE,
                                                row -> row.getTimestamp(1).toInstant()))
                        .orElseThrow());
    }

    /** Another vault of the same place has another epoch, so its key is not touched. */
    @Test
    void aWorkOfAnotherEpochDropsNothing() {
        VaultRef vault = memory.open();

        use.drop(vault.id(), 2);
        assertTrue(memory.isOpen(vault.id()));

        OpenVault open = memory.objectOf(vault);
        use.drop(vault.id(), 1);
        TestMemory.until(() -> !memory.isOpen(vault.id()));
        TestMemory.until(() -> TestMemory.keyArray(open)[0] == 0);
        assertArrayEquals(new byte[32], TestMemory.keyArray(open));
        assertFalse(memory.isOpen(vault.id()));
    }
}
