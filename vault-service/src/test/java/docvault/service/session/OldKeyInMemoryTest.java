package docvault.service.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.service.db.Binder;
import docvault.service.log.LogLines;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultClosingDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.Refusal;
import io.vertx.core.json.JsonObject;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The vault key of the epoch before is in memory only as long as its vault (docs/spec/01, 11). */
@Covers({"FR-03", "NFR-02"})
class OldKeyInMemoryTest {

    private final TestMemory memory = new TestMemory(8);

    @AfterEach
    void close() {
        memory.close();
    }

    @Test
    void aKeyChangeKeepsTheOldKeyUntilTheVaultCloses() throws Exception {
        VaultRef vault = memory.open();
        OpenVault old = memory.objectOf(vault);
        byte[] before = TestMemory.keyArray(old).clone();

        changeTheKey(vault);

        OpenVault next = memory.objectOf(vault);
        byte[] kept = oldKeyArray(next);
        assertArrayEquals(before, kept);
        assertArrayEquals(new byte[32], TestMemory.keyArray(old));

        memory.deleteSessions(vault);
        memory.vaults.dropWithoutSession(vault.id());
        TestMemory.until(() -> Arrays.equals(new byte[32], kept));
        assertArrayEquals(new byte[32], TestMemory.keyArray(next));
    }

    private void changeTheKey(VaultRef vault) throws Exception {
        SessionName session = memory.addSession(memory.userOf(vault), TestMemory.IDLE);
        memory.vaults
                .exchangeOf(vault.id())
                .run(
                        session,
                        (tx, ref, now, next) -> {
                            VaultRef changed =
                                    new VaultDao().nextEpoch(tx, ref).orElseThrow().ref();
                            tx.update("UPDATE session.vault_session SET epoch = 2", Binder.NONE);
                            return new NewKeyWork.Done<>("TEST-done", Optional.of(changed), true);
                        });
    }

    /** The next change can have begun already. Its old key must stay. */
    @Test
    void theEndOfAChangeTakesOnlyItsOwnOldKey() throws Exception {
        VaultRef vault = memory.open();
        changeTheKey(vault);
        OpenVault next = memory.objectOf(vault);
        byte[] kept = oldKeyArray(next);
        BackgroundUse use = new BackgroundUse(memory.vaults);
        BlockedUse<Boolean> reader =
                new BlockedUse<>(memory.vaults, vault.id(), (tx, ref, open) -> open.hasOldKey());

        use.forgetOldKey(vault.id(), 3);
        // A wrong one would wait behind the reader now.
        Thread.sleep(200);
        assertFalse(TestMemory.lockOf(next).hasQueuedThreads(), "another epoch takes the old key");
        use.forgetOldKey(vault.id(), 2);

        assertTrue(reader.end(), "a use lost its key");
        TestMemory.until(() -> Arrays.equals(new byte[32], kept));
        boolean hasOldKey =
                memory.vaults.withVault(vault.id(), (tx, ref, open) -> open.hasOldKey());
        assertFalse(hasOldKey);
        assertTrue(memory.isOpen(vault.id()));
    }

    /** No key change does this while the vault is in memory. So somebody changed the database. */
    @Test
    void anotherEpochThanInMemoryIsAnAlarm() {
        VaultRef vault = memory.open();
        memory.users.asUser(memory.userOf(vault), TestVaults::raiseEpoch);

        List<JsonObject> lines =
                LogLines.of(() ->
                        assertThrows(
                                Refusal.class,
                                () ->
                                        memory.vaults.withVault(
                                                vault.id(), (tx, ref, open) -> "TEST-none")));

        assertEquals(1, lines.size(), lines::toString);
        assertEquals("security_alarm", lines.getFirst().getString("event"));
        assertEquals("vault_epoch_wrong", lines.getFirst().getString("failureCode"));
    }

    /** Another instance has closed the vault, and this one still has its key. */
    @Test
    void theNewEpochOfAVaultInDeletionIsNoAlarm() {
        VaultRef vault = memory.open();
        memory.users.asUser(
                memory.userOf(vault),
                tx -> {
                    new VaultClosingDao().close(tx, vault);
                    return true;
                });

        List<JsonObject> lines =
                LogLines.of(() ->
                        assertThrows(
                                Refusal.class,
                                () ->
                                        memory.vaults.withVault(
                                                vault.id(), (tx, ref, open) -> "TEST-none")));

        assertTrue(lines.isEmpty(), lines::toString);
        assertFalse(memory.isOpen(vault.id()));
    }

    /** A lock and a normal end are no alarm. */
    @Test
    void aVaultWithoutASessionIsNoAlarm() {
        VaultRef vault = memory.open();
        memory.deleteSessions(vault);

        List<JsonObject> lines = LogLines.of(() -> memory.vaults.dropWithoutSession(vault.id()));

        assertTrue(lines.isEmpty(), lines::toString);
        assertFalse(memory.isOpen(vault.id()));
    }

    @SuppressWarnings("unchecked")
    private static byte[] oldKeyArray(OpenVault vault) throws ReflectiveOperationException {
        Field key = OpenVault.class.getDeclaredField("oldKey");
        key.setAccessible(true);
        Field bytes = KeyBytes.class.getDeclaredField("bytes");
        bytes.setAccessible(true);
        return (byte[]) bytes.get(((Optional<KeyBytes>) key.get(vault)).orElseThrow());
    }
}
