package docvault.service.period.dao;

import static docvault.service.period.dao.FrozenCopies.CONTENT;
import static docvault.service.period.dao.FrozenCopies.DAO;
import static docvault.service.period.dao.FrozenCopies.KEY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.crypto.NotOpened;
import docvault.service.content.TestFrozenFiling;
import docvault.service.db.Binder;
import docvault.service.period.FilingId;
import docvault.service.period.FrozenFilingFormat;
import docvault.service.period.FrozenFilingId;
import docvault.service.period.LockedFrozenFiling;
import docvault.service.period.RelockedCopy;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** T-ISO-06 for a DAO: no frozen copy of another user. Also the copies of a return. */
@Covers("NFR-12")
class FrozenFilingDaoTest {

    private static FrozenCopies copies;
    private static TestVaults vaults;

    private String user;
    private FilingId filing;

    @BeforeAll
    static void connect() {
        copies = new FrozenCopies();
        vaults = copies.vaults;
    }

    @AfterAll
    static void close() {
        copies.close();
    }

    @BeforeEach
    void addFiling() {
        user = vaults.add();
        filing = copies.addFiling(user);
    }

    @Test
    void theCopiesOfAReturnComeBackWithTheNewestFirst() {
        assertEquals(List.of(), copies.ofFiling(user, filing));
        FrozenFilingId first = copies.addWithKey(user, filing);
        FrozenFilingId second = copies.addWithKey(user, filing);
        copies.addWithKey(user, copies.addFiling(user));

        List<LockedFrozenFiling> found = copies.ofFiling(user, filing);

        assertEquals(
                List.of(second.value(), first.value()),
                found.stream().map(copy -> copy.record().id()).toList());
        LockedFrozenFiling oldest = copies.one(user, first).orElseThrow();
        assertEquals(filing, oldest.filingId());
        assertEquals(found.getLast().createdAt(), oldest.createdAt());
        assertTrue(found.getFirst().createdAt().isAfter(oldest.createdAt()));
        copies.assertCopy(user, first, CONTENT, KEY);
    }

    /** A lost key is a fault. A key of another version does not belong to a copy. */
    @Test
    void aCopyWithoutItsKeyIsAFault() {
        FrozenFilingId id =
                vaults.with(
                        user,
                        (tx, vault) -> {
                            FrozenFilingId added = FrozenCopies.add(tx, vault, filing, CONTENT);
                            FrozenCopies.addKey(tx, vault, added, 2, KEY);
                            return added;
                        });

        assertThrows(IllegalStateException.class, () -> copies.one(user, id));
        assertThrows(IllegalStateException.class, () -> copies.ofFiling(user, filing));
    }

    @Test
    void onlyTheNamedCopyGoes() {
        FrozenFilingId first = copies.addWithKey(user, filing);
        FrozenFilingId second = copies.addWithKey(user, filing);

        assertTrue(copies.delete(user, first));

        assertFalse(copies.delete(user, first));
        assertEquals(Optional.empty(), copies.one(user, first));
        copies.assertCopy(user, second, CONTENT, KEY);
    }

    /** User B holds the proof of the vault of A, which no code can really do. */
    @Test
    void theVaultOfAnotherUserIsRefused() throws NotOpened {
        String b = vaults.add();
        VaultRef vaultOfA = vaults.load(user);
        try (KeyBytes key = KeyBytes.random()) {
            FrozenFilingId id = copies.addLocked(user, filing, key);
            byte[] stored = copies.record(user, id).lockedContent();
            RelockedCopy copy = RelockedCopy.of(vaultOfA.id(), copies.record(user, id), key, key);

            assertTrue(vaults.asUser(b, tx -> DAO.one(tx, vaultOfA, id)).isEmpty());
            assertTrue(vaults.asUser(b, tx -> DAO.ofFiling(tx, vaultOfA, filing)).isEmpty());
            assertFalse(vaults.holds(b, vaultOfA, (tx, vault) -> DAO.lockAgain(tx, vault, copy)));
            assertFalse(vaults.holds(b, vaultOfA, (tx, vault) -> DAO.delete(tx, vault, id)));
            assertRefused(
                    () -> vaults.asUser(b, tx -> FrozenCopies.add(tx, vaultOfA, filing, CONTENT)));

            copies.assertCopy(user, id, stored, KEY);
        }
    }

    /** The IDs are right, but the vault is the own one. */
    @Test
    void aCopyOfAnotherVaultIsNotFound() throws NotOpened {
        String b = vaults.add();
        try (KeyBytes key = KeyBytes.random()) {
            FrozenFilingId id = copies.addLocked(user, filing, key);
            byte[] stored = copies.record(user, id).lockedContent();
            RelockedCopy copy =
                    RelockedCopy.of(vaults.load(user).id(), copies.record(user, id), key, key);

            assertEquals(Optional.empty(), copies.one(b, id));
            assertEquals(List.of(), copies.ofFiling(b, filing));
            assertFalse(vaults.holds(b, (tx, vault) -> DAO.lockAgain(tx, vault, copy)));
            assertFalse(copies.delete(b, id));
            assertRefused(
                    () ->
                            vaults.with(
                                    b,
                                    (tx, vault) -> FrozenCopies.add(tx, vault, filing, CONTENT)));

            copies.assertCopy(user, id, stored, KEY);
        }
    }

    /** Raw SQL without a filter. Only the policy of the table stands between the users. */
    @Test
    void rawSqlReachesNoCopyOfAnotherUser() {
        String b = vaults.add();
        FrozenFilingId id = copies.addWithKey(user, filing);

        assertEquals(1, rows(user).size());
        assertEquals(List.of(), rows(b));
        assertEquals(0, change(b, "UPDATE vault.frozen_filing SET locked_content = '\\x0105'"));
        assertEquals(0, change(b, "DELETE FROM vault.frozen_filing"));

        copies.assertCopy(user, id, CONTENT, KEY);
    }

    /** The search looks for the bytes in the form in which PostgreSQL writes a whole row. */
    @Test
    void noLabelAmountOrDateIsReadableInTheRow() throws NotOpened {
        byte[] opened = new FrozenFilingFormat().write(TestFrozenFiling.CONTENT);
        byte[] readable = ByteBuffer.allocate(1 + opened.length).put((byte) 1).put(opened).array();
        // The search finds the texts when the service forgets the lock.
        String other = vaults.add();
        FilingId ofOther = copies.addFiling(other);
        vaults.with(other, (tx, vault) -> FrozenCopies.add(tx, vault, ofOther, readable));

        try (KeyBytes key = KeyBytes.random()) {
            FrozenFilingId id = copies.addLocked(user, filing, key);

            for (String secret : List.of("TEST-", "\"0.01\"", "\"filedOn\":\"1970-01-01\"")) {
                String hex = HexFormat.of().formatHex(secret.getBytes(StandardCharsets.UTF_8));
                assertTrue(rows(other).getFirst().contains(hex), secret);
                assertFalse(rows(user).getFirst().contains(hex), secret);
            }
            assertEquals(TestFrozenFiling.CONTENT, copies.open(user, id, key));
        }
    }

    /** All copies that the user can see, with each column. */
    private static List<String> rows(String sub) {
        String sql = "SELECT f::text FROM vault.frozen_filing f";
        return vaults.asUser(sub, tx -> tx.list(sql, Binder.NONE, row -> row.getString(1)));
    }

    private static int change(String sub, String sql) {
        return vaults.asUser(sub, tx -> tx.update(sql, Binder.NONE));
    }

    private static void assertRefused(Executable work) {
        assertEquals(ErrorCode.INTERNAL_ERROR, assertThrows(Refusal.class, work).code());
    }
}
