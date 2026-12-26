package docvault.service.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.ContentPart;
import docvault.crypto.KeyBytes;
import docvault.crypto.NotOpened;
import docvault.service.db.Binder;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.LockedDataKey;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** Each use of a vault key needs a session that has not ended (docs/spec/01, section 11.2). */
@Covers({"FR-06", "NFR-02"})
class OpenVaultUseTest {

    private static final DataKeyName NAME =
            new DataKeyName("value_set", UUID.randomUUID(), ContentPart.VALUES, 2);

    private final TestMemory memory = new TestMemory(8);

    @AfterEach
    void close() {
        memory.close();
    }

    @Test
    void aDataKeyOpensOnlyWithItsNameItsEpochAndItsVault() {
        VaultRef vault = memory.open();
        VaultRef other = memory.open();
        try (KeyBytes dataKey = KeyBytes.random()) {
            byte[] locked = lock(vault, dataKey);
            assertFalse(Arrays.equals(dataKey.copy(), locked));

            try (KeyBytes again = openKey(vault, NAME, 1, locked)) {
                assertTrue(dataKey.isSameAs(again));
            }

            DataKeyName newer = new DataKeyName("value_set", NAME.recordId(), NAME.part(), 3);
            assertDamaged(() -> openKey(vault, newer, 1, locked));
            assertDamaged(() -> openKey(vault, NAME, 2, locked));
            assertDamaged(() -> openKey(other, NAME, 1, locked));
        }
    }

    @Test
    void theWorkIsInATransactionOfTheUserOfTheVault() {
        VaultRef vault = memory.open();

        String user =
                memory.vaults.withVault(
                        vault.id(),
                        (tx, ref, open) -> {
                            assertEquals(vault.id(), ref.id());
                            assertEquals(1, ref.epoch());
                            return tx.one(
                                            "SELECT owner_sub FROM vault.vault",
                                            Binder.NONE,
                                            row -> row.getString(1))
                                    .orElseThrow();
                        });

        assertEquals(memory.userOf(vault), user);
    }

    @Test
    void withoutARowEachUseIsRefusedAndTheKeyIsOverwritten() {
        VaultRef deleted = memory.open();
        VaultRef ended = memory.open();
        SessionName session = memory.addSession(memory.userOf(ended), TestMemory.IDLE);
        byte[] deletedKey = TestMemory.keyArray(memory.objectOf(deleted));
        byte[] endedKey = TestMemory.keyArray(memory.objectOf(ended));
        assertFalse(Arrays.equals(new byte[32], deletedKey));
        assertFalse(Arrays.equals(new byte[32], endedKey));
        memory.deleteSessions(deleted);
        memory.endSessions(ended);

        assertLocked(() -> memory.vaults.withVault(deleted.id(), OpenVaultUseTest::noWork));
        assertLocked(() -> memory.vaults.withVault(ended.id(), session, OpenVaultUseTest::noWork));

        assertEquals(List.of(), List.copyOf(memory.vaults.openNow()));
        assertEquals(TestMemory.opened(deleted), memory.event());
        assertEquals(TestMemory.opened(ended), memory.event());
        assertTrue(memory.event().startsWith("closed "));
        assertTrue(memory.event().startsWith("closed "));
        assertArrayEquals(new byte[32], deletedKey);
        assertArrayEquals(new byte[32], endedKey);
        assertLocked(() -> memory.vaults.withVault(ended.id(), OpenVaultUseTest::noWork));
    }

    @Test
    void aRequestNeedsItsOwnRowAndDoesNotCloseTheVaultOfTheOthers() {
        VaultRef vault = memory.open();
        SessionName session = memory.addSession(memory.userOf(vault), TestMemory.IDLE);
        SessionName ended = memory.addSession(memory.userOf(vault), Duration.ofSeconds(-1));
        VaultRef other = memory.open();
        SessionName foreign = memory.addSession(memory.userOf(other), TestMemory.IDLE);

        int epoch = memory.vaults.withVault(vault.id(), session, (tx, ref, open) -> open.epoch());
        assertEquals(1, epoch);
        for (SessionName wrong :
                List.of(ended, foreign, new SessionName(session.lookupId(), "TEST-other"))) {
            assertLocked(
                    () -> memory.vaults.withVault(vault.id(), wrong, OpenVaultUseTest::noWork));
        }

        assertTrue(memory.isOpen(vault.id()));
        assertWorks(vault);
    }

    /** The unlock compares its key, because somebody can write a false one into the database. */
    @Test
    void onlyAnotherKeyOfTheSameEpochIsSeen() {
        VaultRef vault = memory.open();
        OpenVault open = memory.objectOf(vault);
        VaultRef closed = memory.users.load(memory.users.add());
        try (KeyBytes same = KeyBytes.copyOf(TestMemory.keyArray(open));
                KeyBytes other = KeyBytes.random()) {
            assertFalse(memory.vaults.hasOtherKey(vault, same));
            assertTrue(memory.vaults.hasOtherKey(vault, other));
            assertFalse(memory.vaults.hasOtherKey(closed, other));
            VaultRef newer = memory.users.asUser(memory.userOf(vault), TestVaults::raiseEpoch);
            assertFalse(memory.vaults.hasOtherKey(newer, other));
        }
    }

    @Test
    void aVaultThatIsNotInMemoryIsLocked() {
        String user = memory.users.add();
        memory.addSession(user, TestMemory.IDLE);
        VaultId id = memory.users.load(user).id();

        assertLocked(() -> memory.vaults.withVault(id, OpenVaultUseTest::noWork));
    }

    @Test
    void anotherEpochInTheDatabaseDropsTheOldKey() {
        VaultRef vault = memory.open();
        byte[] key = TestMemory.keyArray(memory.objectOf(vault));
        memory.users.asUser(memory.userOf(vault), TestVaults::raiseEpoch);
        memory.addSession(memory.userOf(vault), TestMemory.IDLE);

        assertLocked(() -> memory.vaults.withVault(vault.id(), OpenVaultUseTest::noWork));

        assertEquals(TestMemory.opened(vault), memory.event());
        assertEquals(TestMemory.closed(vault), memory.event());
        assertArrayEquals(new byte[32], key);
    }

    /** The session ends between the check and the work. The key goes only after the running use. */
    @Test
    void aRunningUseEndsWithItsKeyAndNoNewOneStarts() {
        VaultRef vault = memory.open();
        byte[] key = TestMemory.keyArray(memory.objectOf(vault));
        assertEquals(TestMemory.opened(vault), memory.event());
        try (KeyBytes dataKey = KeyBytes.random()) {
            byte[] locked = lock(vault, dataKey);
            BlockedUse<KeyBytes> running =
                    new BlockedUse<>(
                            memory.vaults,
                            vault.id(),
                            (tx, ref, open) ->
                                    open.openDataKey(new LockedDataKey(id(), NAME, 1, locked)));
            memory.deleteSessions(vault);

            assertLocked(() -> memory.vaults.withVault(vault.id(), OpenVaultUseTest::noWork));
            assertFalse(memory.isOpen(vault.id()));
            assertLocked(() -> memory.vaults.withVault(vault.id(), OpenVaultUseTest::noWork));
            assertFalse(Arrays.equals(new byte[32], key));
            assertTrue(memory.events.isEmpty());

            try (KeyBytes opened = running.end()) {
                assertTrue(dataKey.isSameAs(opened));
            }
        }
        assertEquals(TestMemory.closed(vault), memory.event());
        assertArrayEquals(new byte[32], key);
    }

    @Test
    void afterAFaultInTheWorkTheVaultIsOpenAndCanStillBeDropped() {
        VaultRef vault = memory.open();
        byte[] key = TestMemory.keyArray(memory.objectOf(vault));

        assertThrows(
                ArithmeticException.class,
                () ->
                        memory.vaults.withVault(
                                vault.id(),
                                (tx, ref, open) -> {
                                    tx.update("DELETE FROM session.vault_session", Binder.NONE);
                                    throw new ArithmeticException("TEST");
                                }));

        assertWorks(vault);
        memory.deleteSessions(vault);
        assertLocked(() -> memory.vaults.withVault(vault.id(), OpenVaultUseTest::noWork));
        assertEquals(TestMemory.opened(vault), memory.event());
        assertEquals(TestMemory.closed(vault), memory.event());
        assertArrayEquals(new byte[32], key);
    }

    @Test
    void anObjectThatSomebodyKeptWorksNoLonger() {
        VaultRef vault = memory.open();
        OpenVault kept = memory.objectOf(vault);
        try (KeyBytes dataKey = KeyBytes.random()) {
            LockedDataKey row = new LockedDataKey(id(), NAME, 1, lock(vault, dataKey));

            assertThrows(IllegalStateException.class, () -> kept.openDataKey(row));
            assertThrows(IllegalStateException.class, () -> kept.lockDataKey(NAME, dataKey));
        }
    }

    @Test
    void noTextAndNoMethodGivesTheVaultKey() {
        VaultRef vault = memory.open();

        String text = memory.objectOf(vault).toString();

        assertEquals("OpenVault[" + vault.id().value() + ", epoch 1]", text);
        List<String> giveKeys =
                Arrays.stream(OpenVault.class.getDeclaredMethods())
                        .filter(method -> method.getReturnType() == KeyBytes.class)
                        .map(Method::getName)
                        .toList();
        assertEquals(List.of("openDataKey"), giveKeys);
    }

    private byte[] lock(VaultRef vault, KeyBytes dataKey) {
        return memory.vaults.withVault(
                vault.id(), (tx, ref, open) -> open.lockDataKey(NAME, dataKey));
    }

    private KeyBytes openKey(VaultRef vault, DataKeyName name, int epoch, byte[] locked) {
        LockedDataKey row = new LockedDataKey(id(), name, epoch, locked);
        return memory.vaults.withVault(vault.id(), (tx, ref, open) -> open.openDataKey(row));
    }

    private static UUID id() {
        return UUID.randomUUID();
    }

    private void assertWorks(VaultRef vault) {
        int epoch = memory.vaults.withVault(vault.id(), (tx, ref, open) -> open.epoch());
        assertEquals(vault.epoch(), epoch);
    }

    private static int noWork(Object tx, VaultRef ref, OpenVault vault) {
        throw new AssertionError("the work must not start");
    }

    private static void assertLocked(Executable use) {
        assertEquals(ErrorCode.VAULT_LOCKED, assertThrows(Refusal.class, use).code());
    }

    private static void assertDamaged(Executable use) {
        Refusal refusal = assertThrows(Refusal.class, use);
        assertEquals(ErrorCode.INTERNAL_ERROR, refusal.code());
        assertInstanceOf(NotOpened.class, refusal.getCause());
    }
}
