package docvault.service.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** T-SES-10: one more vault than L61 is refused, and the open vaults keep working. */
@Covers("NFR-51")
class OpenVaultCountTest {

    private static final int MOST = 8;

    private final TestMemory memory = new TestMemory(MOST);

    @AfterEach
    void close() {
        memory.close();
    }

    @Test
    void theNinthVaultIsRefusedBeforeItsSessionAndTheOthersWork() {
        List<VaultRef> open = openAll();
        String ninth = memory.users.add();
        AtomicInteger sessions = new AtomicInteger();

        assertRefused(ErrorCode.VAULT_CAPACITY_REACHED, ninth, sessions::incrementAndGet);

        assertEquals(0, sessions.get());
        assertEquals(MOST, memory.vaults.openNow().size());
        for (VaultRef vault : open) {
            assertWorks(vault);
        }
    }

    @Test
    void aVaultThatClosesStillHasItsPlace() {
        VaultRef first = openAll().getFirst();
        BlockedUse<Integer> running =
                new BlockedUse<>(memory.vaults, first.id(), (tx, ref, vault) -> vault.epoch());
        memory.deleteSessions(first);
        assertLocked(first);
        String ninth = memory.users.add();

        assertRefused(ErrorCode.VAULT_CAPACITY_REACHED, ninth, () -> {});

        assertEquals(1, running.end());
        TestMemory.until(() -> tryToOpen(ninth));
        assertEquals(MOST, memory.vaults.openNow().size());
        assertWorks(memory.users.load(ninth));
    }

    @Test
    void aSecondUnlockOfAnOpenVaultNeedsNoPlaceAndOnlyWritesItsRow() {
        VaultRef vault = openAll().getFirst();
        OpenVault before = memory.objectOf(vault);

        memory.open(memory.userOf(vault));

        assertSame(before, memory.objectOf(vault));
        assertEquals(MOST, memory.events.size());
        assertEquals(MOST, memory.vaults.openNow().size());
    }

    @Test
    void twoUnlocksOfOneVaultAtTheSameTimeOpenItOnce() {
        String user = memory.users.add();
        List<CompletableFuture<Void>> unlocks = new ArrayList<>();
        for (int count = 0; count < 4; count++) {
            unlocks.add(
                    CompletableFuture.runAsync(
                            () -> memory.open(user), work -> Thread.ofVirtual().start(work)));
        }
        unlocks.forEach(CompletableFuture::join);

        VaultRef vault = memory.users.load(user);
        assertEquals(Set.of(vault.id()), memory.vaults.openNow());
        assertEquals(List.of(TestMemory.opened(vault)), List.copyOf(memory.events));
        assertWorks(vault);
    }

    @Test
    void anUnlockThatFailsGivesItsPlaceBack() {
        try (TestMemory one = new TestMemory(1)) {
            String user = one.users.add();
            VaultRef vault = one.users.load(user);
            try (KeyBytes key = KeyBytes.random()) {
                assertThrows(
                        ArithmeticException.class,
                        () ->
                                one.vaults.open(
                                        vault,
                                        user,
                                        VaultKeys.only(key),
                                        OpenVaultCountTest::fail));
                Refusal noRow =
                        assertThrows(
                                Refusal.class,
                                () -> one.vaults.open(vault, user, VaultKeys.only(key), () -> {}));
                assertEquals(ErrorCode.VAULT_LOCKED, noRow.code());
            }
            assertTrue(one.vaults.openNow().isEmpty());
            assertTrue(one.events.isEmpty());

            one.open(user);

            assertTrue(one.isOpen(vault.id()));
        }
    }

    /** After a key change the vault opens with the new key, also when nobody used the old one. */
    @Test
    void aNewEpochTakesThePlaceOfTheOldOneAndNeverTheOtherWay() {
        VaultRef old = memory.open();
        String user = memory.userOf(old);
        byte[] oldKey = TestMemory.keyArray(memory.objectOf(old));
        memory.users.asUser(user, TestVaults::raiseEpoch);

        VaultRef current = memory.open(user);

        assertEquals(2, current.epoch());
        assertArrayEquals(new byte[32], oldKey);
        assertWorks(current);
        assertEquals(
                List.of(TestMemory.opened(old), TestMemory.closed(old), TestMemory.opened(current)),
                List.copyOf(memory.events));
        try (KeyBytes key = KeyBytes.random()) {
            Refusal late =
                    assertThrows(
                            Refusal.class,
                            () -> memory.vaults.open(old, user, VaultKeys.only(key), () -> {}));
            assertEquals(ErrorCode.VAULT_LOCKED, late.code());
        }
        assertWorks(current);
    }

    private List<VaultRef> openAll() {
        List<VaultRef> open = new ArrayList<>();
        for (int count = 0; count < MOST; count++) {
            open.add(memory.open());
        }
        return open;
    }

    private void assertWorks(VaultRef vault) {
        int epoch = memory.vaults.withVault(vault.id(), (tx, ref, open) -> open.epoch());
        assertEquals(vault.epoch(), epoch);
    }

    private void assertLocked(VaultRef vault) {
        Refusal refusal = assertThrows(Refusal.class, () -> memory.objectOf(vault));
        assertEquals(ErrorCode.VAULT_LOCKED, refusal.code());
        assertFalse(memory.isOpen(vault.id()));
    }

    private void assertRefused(ErrorCode code, String user, Runnable startSession) {
        VaultRef vault = memory.users.load(user);
        try (KeyBytes key = KeyBytes.random()) {
            Refusal refusal =
                    assertThrows(
                            Refusal.class,
                            () ->
                                    memory.vaults.open(
                                            vault, user, VaultKeys.only(key), startSession));
            assertEquals(code, refusal.code());
        }
    }

    private boolean tryToOpen(String user) {
        try {
            memory.open(user);
            return true;
        } catch (Refusal e) {
            assertEquals(ErrorCode.VAULT_CAPACITY_REACHED, e.code());
            return false;
        }
    }

    private static void fail() {
        throw new ArithmeticException("TEST");
    }
}
