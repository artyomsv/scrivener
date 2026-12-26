package docvault.service.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The change of the key in memory, together with its transaction (docs/spec/01, section 16.1). */
@Covers({"FR-14", "NFR-02"})
class KeyExchangeTest {

    private static final long LONG_SECONDS = 30;

    private final TestMemory memory = new TestMemory(8);

    private VaultRef vault;
    private SessionName session;

    @BeforeEach
    void openAVault() {
        vault = memory.open();
        session = memory.addSession(memory.userOf(vault), TestMemory.IDLE);
    }

    @AfterEach
    void close() {
        memory.close();
    }

    @Test
    void afterTheCommitOnlyTheNewKeyIsInMemory() {
        OpenVault old = memory.objectOf(vault);

        assertEquals("TEST-done", run(KeyExchangeTest::change));

        OpenVault next = memory.objectOf(vault);
        assertEquals(old.epoch() + 1, next.epoch());
        assertArrayEquals(new byte[32], TestMemory.keyArray(old));
        assertFalse(isZero(next));
    }

    @Test
    void aRefusedChangeLeavesTheOldKey() {
        OpenVault old = memory.objectOf(vault);
        OpenVault[] kept = new OpenVault[1];

        Refusal refusal =
                assertThrows(
                        Refusal.class,
                        () ->
                                run((tx, ref, before, next) -> {
                                    kept[0] = next;
                                    change(tx, ref, before, next);
                                    throw new Refusal(ErrorCode.FRESH_CHECK_REQUIRED);
                                }));

        assertEquals(ErrorCode.FRESH_CHECK_REQUIRED, refusal.code());
        assertSame(old, memory.objectOf(vault));
        assertFalse(isZero(old));
        assertTrue(isZero(kept[0]), "nobody needs the new key");
    }

    /** Stop C3: the database can have the old key or the new one. */
    @Test
    void afterAnUnknownCommitNoKeyIsInMemory() {
        OpenVault old = memory.objectOf(vault);
        memory.failNextCommit("08006");

        assertThrows(RuntimeException.class, () -> run(KeyExchangeTest::change));

        TestMemory.until(() -> isZero(old));
        assertFalse(memory.isOpen(vault.id()));
    }

    @Test
    void withoutItsSessionThereIsNoChange() {
        SessionName unknown = new SessionName(new byte[32], "TEST-login");

        Refusal refusal =
                assertThrows(
                        Refusal.class,
                        () ->
                                memory.vaults
                                        .exchangeOf(vault.id())
                                        .run(unknown, KeyExchangeTest::change));

        assertEquals(ErrorCode.VAULT_LOCKED, refusal.code());
        assertEquals(vault.epoch(), memory.objectOf(vault).epoch());
    }

    /** It starts before the change and must not read with the old key after it. */
    @Test
    void aUseDuringTheChangeWaitsAndGetsTheNewKey() throws Exception {
        ReentrantReadWriteLock uses = TestMemory.lockOf(memory.objectOf(vault));
        CompletableFuture<?>[] use = new CompletableFuture<?>[1];

        run((tx, ref, old, next) -> {
            use[0] =
                    CompletableFuture.supplyAsync(
                            () ->
                                    memory.vaults.withVault(
                                            vault.id(), (same, now, open) -> open.epoch()),
                            work -> Thread.ofVirtual().start(work));
            TestMemory.until(uses::hasQueuedThreads);
            return change(tx, ref, old, next);
        });

        assertEquals(vault.epoch() + 1, use[0].get(LONG_SECONDS, TimeUnit.SECONDS));
    }

    /** The lock does not wait for the change, so the change must look again at its end. */
    @Test
    void aLockDuringTheChangeDropsTheVaultAtItsEnd() {
        OpenVault old = memory.objectOf(vault);

        run((tx, ref, before, next) -> {
            CompletableFuture.runAsync(
                            () -> {
                                memory.deleteSessions(vault);
                                memory.vaults.dropWithoutSession(vault.id());
                            },
                            work -> Thread.ofVirtual().start(work))
                    .orTimeout(LONG_SECONDS, TimeUnit.SECONDS)
                    .join();
            assertTrue(memory.isOpen(vault.id()));
            return new NewKeyWork.Done<>("TEST-done", Optional.empty());
        });

        assertFalse(memory.isOpen(vault.id()));
        TestMemory.until(() -> isZero(old));
    }

    private <T> T run(NewKeyWork<T> work) {
        return memory.vaults.exchangeOf(vault.id()).run(session, work);
    }

    /** What the database part of a key change does with the epoch. */
    private static NewKeyWork.Done<String> change(
            Tx tx, VaultRef ref, OpenVault old, OpenVault next) {
        VaultRef changed = new VaultDao().nextEpoch(tx, ref).orElseThrow().ref();
        assertEquals(changed.epoch(), next.epoch());
        tx.update("UPDATE session.vault_session SET epoch = " + changed.epoch(), Binder.NONE);
        return new NewKeyWork.Done<>("TEST-done", Optional.of(changed));
    }

    private static boolean isZero(OpenVault vault) {
        for (byte one : TestMemory.keyArray(vault)) {
            if (one != 0) {
                return false;
            }
        }
        return true;
    }
}
