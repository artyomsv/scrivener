package docvault.service.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.service.ops.InstanceLockLost;
import docvault.service.session.TestMemory.Alarm;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.runtime.ShutdownEvent;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** What drops a vault from memory, and in which order (docs/spec/01, section 11). */
@Covers({"FR-06", "NFR-02"})
class OpenVaultDropTest {

    private final TestMemory memory = new TestMemory(8);

    @AfterEach
    void close() {
        memory.close();
    }

    @Test
    void theTimerDropsAVaultWithoutAUseWhenItsLastSessionEnds() {
        VaultRef vault = memory.open();
        byte[] key = keyOf(vault);
        Alarm alarm = memory.alarm();
        assertTrue(alarm.time().compareTo(TestMemory.IDLE) <= 0);
        assertTrue(alarm.time().compareTo(TestMemory.IDLE.minusMinutes(1)) > 0);
        memory.endSessions(vault);

        alarm.work().run();

        assertFalse(memory.isOpen(vault.id()));
        assertEquals(TestMemory.opened(vault), memory.event());
        assertEquals(TestMemory.closed(vault), memory.event());
        assertArrayEquals(new byte[32], key);
        assertTrue(memory.alarms.isEmpty());
    }

    @Test
    void theTimerWaitsForTheLastSessionOfTheVault() {
        VaultRef vault = memory.open();
        Duration longer = TestMemory.IDLE.plusMinutes(20);
        memory.addSession(memory.userOf(vault), longer);

        memory.alarm().work().run();

        assertTrue(memory.isOpen(vault.id()));
        Duration next = memory.alarm().time();
        assertTrue(next.compareTo(longer) <= 0);
        assertTrue(next.compareTo(longer.minusMinutes(1)) > 0);
    }

    @Test
    void theEndOfOneSessionDropsTheVaultOnlyWithoutAnotherOne() {
        VaultRef vault = memory.open();
        memory.alarm();

        memory.vaults.dropWithoutSession(vault.id());
        assertTrue(memory.isOpen(vault.id()));
        memory.deleteSessions(vault);
        memory.vaults.dropWithoutSession(vault.id());

        assertFalse(memory.isOpen(vault.id()));
        assertTrue(memory.alarms.isEmpty(), "no second timer");
    }

    /** The first vault is gone. Its timer must not close the next one with the same ID. */
    @Test
    void anOldTimerDoesNotTouchTheVaultThatIsOpenAgain() {
        VaultRef vault = memory.open();
        Alarm old = memory.alarm();
        memory.deleteSessions(vault);
        assertLocked(vault);
        memory.open(memory.userOf(vault));
        memory.alarm();

        old.work().run();

        assertTrue(memory.isOpen(vault.id()));
        assertTrue(memory.alarms.isEmpty());
        assertEquals(3, memory.events.size());
    }

    @Test
    void manyDropsAtTheSameTimeAreOne() {
        VaultRef vault = memory.open();
        Alarm alarm = memory.alarm();
        memory.deleteSessions(vault);
        List<CompletableFuture<Void>> drops = new ArrayList<>();
        for (int count = 0; count < 4; count++) {
            drops.add(start(() -> assertLocked(vault)));
            drops.add(start(alarm.work()));
        }
        drops.add(start(() -> memory.vaults.instanceLockLost(new InstanceLockLost())));
        drops.forEach(CompletableFuture::join);

        memory.vaults.instanceLockLost(new InstanceLockLost());
        assertEquals(
                List.of(TestMemory.opened(vault), TestMemory.closed(vault)),
                List.copyOf(memory.events));
    }

    /** The use found the vault in the list, and the drop starts before the use has the lock. */
    @Test
    void aUseThatStartsTogetherWithTheDropIsRefusedAlsoWithAValidSession() {
        VaultRef vault = memory.open();
        ReentrantReadWriteLock lock = TestMemory.lockOf(memory.objectOf(vault));
        CompletableFuture<Void> use;
        CompletableFuture<Void> drop;
        lock.writeLock().lock();
        try {
            use = start(() -> assertLocked(vault));
            TestMemory.until(lock::hasQueuedThreads);
            drop = start(() -> memory.vaults.instanceLockLost(new InstanceLockLost()));
            TestMemory.until(() -> !memory.isOpen(vault.id()));
        } finally {
            lock.writeLock().unlock();
        }

        use.join();
        drop.join();
    }

    /** The observers of the old end must not hear it after the new start. */
    @Test
    void anUnlockDuringTheDropWaitsForItsEnd() {
        VaultRef vault = memory.open();
        byte[] key = keyOf(vault);
        BlockedUse<Integer> running =
                new BlockedUse<>(memory.vaults, vault.id(), (tx, ref, open) -> open.epoch());
        memory.deleteSessions(vault);
        assertLocked(vault);

        CompletableFuture<Void> unlock = start(() -> memory.open(memory.userOf(vault)));
        // Without the wait it would be ready long before this time ends.
        assertThrows(TimeoutException.class, () -> unlock.get(500, TimeUnit.MILLISECONDS));
        assertFalse(memory.isOpen(vault.id()));
        running.end();
        unlock.join();

        assertTrue(memory.isOpen(vault.id()));
        assertArrayEquals(new byte[32], key);
        assertFalse(Arrays.equals(new byte[32], keyOf(vault)));
        assertEquals(
                List.of(
                        TestMemory.opened(vault),
                        TestMemory.closed(vault),
                        TestMemory.opened(vault)),
                List.copyOf(memory.events));
    }

    @Test
    void theEndComesAfterAllObserversOfTheStart() {
        String user = memory.users.add();
        VaultRef vault = memory.users.load(user);
        memory.onOpened =
                () -> {
                    memory.deleteSessions(vault);
                    assertLocked(vault);
                };

        memory.open(user);

        assertEquals(TestMemory.opened(vault), memory.event());
        assertEquals(TestMemory.closed(vault), memory.event());
    }

    @Test
    void aFaultOfAnObserverLeavesNoKeyInMemory() {
        VaultRef vault = memory.open();
        byte[] key = keyOf(vault);
        memory.onClosed = OpenVaultDropTest::fail;
        memory.vaults.instanceLockLost(new InstanceLockLost());
        assertArrayEquals(new byte[32], key);

        memory.onClosed = () -> {};
        memory.onOpened = OpenVaultDropTest::fail;
        assertThrows(ArithmeticException.class, () -> memory.open(memory.userOf(vault)));
        assertFalse(memory.isOpen(vault.id()));

        memory.onOpened = () -> {};
        memory.open(memory.userOf(vault));
        assertTrue(memory.isOpen(vault.id()));
    }

    @Test
    void aLostInstanceLockDropsAllVaultsBeforeItReturns() {
        List<byte[]> keys = List.of(keyOf(memory.open()), keyOf(memory.open()));

        memory.vaults.instanceLockLost(new InstanceLockLost());

        keys.forEach(key -> assertArrayEquals(new byte[32], key));
        assertTrue(memory.vaults.openNow().isEmpty());
    }

    /** InstanceGuard asks again after a fault, and until then this instance is not ready. */
    @Test
    void aLostInstanceLockIsAFaultWhileAUseStillRuns() {
        VaultRef vault = memory.open();
        BlockedUse<Integer> running =
                new BlockedUse<>(memory.vaults, vault.id(), (tx, ref, open) -> open.epoch());
        InstanceLockLost event = new InstanceLockLost();

        assertThrows(IllegalStateException.class, () -> memory.vaults.instanceLockLost(event));

        assertFalse(memory.isOpen(vault.id()));
        running.end();
        memory.vaults.instanceLockLost(event);
    }

    /** The lock of the user finds no vault in the list yet. Nobody uses the vault after it. */
    @Test
    void aSessionThatEndsDuringTheUnlockLeavesNoKeyInMemory() {
        String user = memory.users.add();
        VaultRef vault = memory.users.load(user);
        memory.beforeListed = () -> memory.deleteSessions(vault);

        memory.open(user);

        assertFalse(memory.isOpen(vault.id()));
        assertEquals(TestMemory.opened(vault), memory.event());
        assertEquals(TestMemory.closed(vault), memory.event());
        assertTrue(memory.alarms.isEmpty());
    }

    /** The lock is lost after the row was written and before the vault is in the list. */
    @Test
    void aVaultThatOpensDuringTheLossIsRefused() {
        String user = memory.users.add();
        VaultRef vault = memory.users.load(user);
        try (KeyBytes key = KeyBytes.random()) {
            Refusal refusal =
                    assertThrows(
                            Refusal.class,
                            () ->
                                    memory.vaults.open(
                                            vault,
                                            user,
                                            VaultKeys.only(key),
                                            () -> {
                                                memory.addSession(user, TestMemory.IDLE);
                                                memory.mayOpen = false;
                                            }));
            assertEquals(ErrorCode.SERVICE_UNAVAILABLE, refusal.code());
        }

        assertTrue(memory.vaults.openNow().isEmpty());
        assertTrue(memory.events.isEmpty());
        memory.vaults.instanceLockLost(new InstanceLockLost());
    }

    @Test
    void theEndOfTheServiceDropsTheKeysAndNotTheRows() {
        VaultRef vault = memory.open();
        byte[] key = keyOf(vault);
        SessionName session = memory.addSession(memory.userOf(vault), TestMemory.IDLE);

        memory.vaults.end(new ShutdownEvent());

        assertArrayEquals(new byte[32], key);
        assertTrue(memory.isValid(vault, session));
        Refusal refusal = assertThrows(Refusal.class, () -> memory.open(memory.userOf(vault)));
        assertEquals(ErrorCode.SERVICE_UNAVAILABLE, refusal.code());
    }

    private byte[] keyOf(VaultRef vault) {
        return TestMemory.keyArray(memory.objectOf(vault));
    }

    private void assertLocked(VaultRef vault) {
        Refusal refusal = assertThrows(Refusal.class, () -> memory.objectOf(vault));
        assertEquals(ErrorCode.VAULT_LOCKED, refusal.code());
    }

    private static CompletableFuture<Void> start(Runnable work) {
        return CompletableFuture.runAsync(work, task -> Thread.ofVirtual().start(task));
    }

    private static void fail() {
        throw new ArithmeticException("TEST");
    }
}
