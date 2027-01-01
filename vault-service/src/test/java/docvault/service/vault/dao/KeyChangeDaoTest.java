package docvault.service.vault.dao;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.ContentPart;
import docvault.service.db.Binder;
import docvault.service.db.ForeignChange;
import docvault.service.db.Tx;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.KeyChange;
import docvault.service.vault.KeyChangeKind;
import docvault.service.vault.KeyChangeState;
import docvault.service.vault.OldVaultKey;
import docvault.service.vault.RunningRelock;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** T-ISO-06 for a DAO: no key change of another user. Also the states of a key change. */
@Covers("NFR-12")
class KeyChangeDaoTest {

    private static final KeyChangeDao DAO = new KeyChangeDao();
    private static final DataKeyDao DATA_KEYS = new DataKeyDao();
    private static final byte[] OLD_KEY = {1, 0};

    private static TestVaults vaults;

    @BeforeAll
    static void connect() {
        vaults = new TestVaults();
    }

    @AfterAll
    static void close() {
        vaults.close();
    }

    @Test
    void aVaultWithoutAKeyChangeHasNone() {
        String user = vaults.add();

        assertEquals(Optional.empty(), vaults.with(user, DAO::newest));
        assertEquals(List.of(), vaults.with(user, DAO::oldKeys));
        assertFalse(vaults.holds(user, (tx, vault) -> DAO.addDone(tx, vault, 1)));
        assertFalse(vaults.holds(user, KeyChangeDaoTest::deleteOldKey));
        assertFalse(vaults.holds(user, DAO::finishRelock));
    }

    @Test
    void aRelockGoesThroughItsStates() {
        String user = vaults.add();
        start(user, KeyChangeKind.RELOCK);

        assertChange(user, KeyChangeState.KEY_CHANGED, 0);
        OldVaultKey old = vaults.with(user, DAO::oldKeys).getFirst();
        assertEquals(1, old.oldEpoch());
        assertEquals(2, old.newEpoch());
        assertArrayEquals(OLD_KEY, old.lockedKey());

        assertTrue(vaults.holds(user, (tx, vault) -> DAO.addDone(tx, vault, 2)));
        assertTrue(vaults.holds(user, (tx, vault) -> DAO.addDone(tx, vault, 1)));
        assertChange(user, KeyChangeState.RELOCKING, 3);

        assertTrue(vaults.holds(user, KeyChangeDaoTest::deleteOldKey));
        assertTrue(vaults.holds(user, DAO::finishRelock));
        assertChange(user, KeyChangeState.DONE, 3);
        assertEquals(List.of(), vaults.with(user, DAO::oldKeys));
        assertFalse(vaults.holds(user, (tx, vault) -> DAO.addDone(tx, vault, 1)));
        assertFalse(vaults.holds(user, DAO::finishRelock));
    }

    @Test
    void aSecondKeyChangeWaitsForTheEndOfTheFirst() {
        String user = vaults.add();
        start(user, KeyChangeKind.RELOCK);

        assertRefused(ErrorCode.KEY_CHANGE_RUNNING, () -> start(user, KeyChangeKind.RELOCK));
        assertEquals(2, vaults.load(user).epoch(), "the refused change left a new epoch");

        vaults.with(user, KeyChangeDaoTest::deleteOldKey);
        vaults.with(user, DAO::finishRelock);
        start(user, KeyChangeKind.RELOCK);
        assertEquals(3, vaults.with(user, DAO::newest).orElseThrow().newEpoch());
    }

    /** Without the old key, nobody could open this data key again. */
    @Test
    void theOldKeyStaysAsLongAsADataKeyNeedsIt() {
        String user = vaults.add();
        DataKeyName name = new DataKeyName("upload", UUID.randomUUID(), ContentPart.CONTENT, 1);
        addKey(user, name);
        start(user, KeyChangeKind.RELOCK);

        assertFalse(vaults.holds(user, KeyChangeDaoTest::deleteOldKey));
        assertEquals(1, vaults.with(user, DAO::oldKeys).size());
        assertTrue(isDeletedWith(user, 1), "one row that does not open is permitted");

        assertTrue(vaults.holds(user, (tx, vault) -> DATA_KEYS.delete(tx, vault, name)));
        assertTrue(vaults.holds(user, KeyChangeDaoTest::deleteOldKey));
    }

    /** Somebody has changed the epoch. The old key can still be the one that opens this row. */
    @ParameterizedTest
    @ValueSource(ints = {0, 3})
    void theOldKeyStaysAlsoForARowWithAForeignEpoch(int epoch) throws Exception {
        String user = vaults.add();
        DataKeyName name = new DataKeyName("upload", UUID.randomUUID(), ContentPart.CONTENT, 1);
        addKey(user, name);
        start(user, KeyChangeKind.RELOCK);
        ForeignChange.make(
                "UPDATE vault.data_key SET epoch = %d WHERE record_id = '%s'"
                        .formatted(epoch, name.recordId()));

        assertFalse(vaults.holds(user, KeyChangeDaoTest::deleteOldKey));
        assertTrue(isDeletedWith(user, 1), "one row that does not open is permitted");
        assertEquals(0, running(user).lostRows(), "it had the old epoch at the start");
    }

    private static void addKey(String user, DataKeyName name) {
        vaults.with(
                user,
                (tx, vault) -> {
                    DATA_KEYS.add(tx, vault, name, OLD_KEY);
                    return name;
                });
    }

    /** The caller has tried this number of rows. The transaction is rolled back. */
    private static boolean isDeletedWith(String user, int most) {
        AtomicBoolean isDeleted = new AtomicBoolean();
        assertThrows(
                IllegalStateException.class,
                () ->
                        vaults.with(
                                user,
                                (tx, vault) -> {
                                    isDeleted.set(DAO.deleteOldKey(tx, vault, most));
                                    throw new IllegalStateException("TEST-rollback");
                                }));
        return isDeleted.get();
    }

    /** New rows, a stop and the end all begin the test of the rows again. */
    @Test
    void thePlaceOfTheTestGoesWithEachChange() {
        String user = vaults.add();
        UUID row = UUID.randomUUID();
        start(user, KeyChangeKind.RELOCK);
        assertEquals(new RunningRelock(Optional.empty(), 0, 0, false), running(user));

        assertTrue(vaults.holds(user, (tx, vault) -> DAO.moveTestPlace(tx, vault, row)));
        assertTrue(vaults.holds(user, (tx, vault) -> DAO.addDone(tx, vault, 0)));
        assertEquals(new RunningRelock(Optional.of(row), 0, 0, false), running(user));

        assertTrue(vaults.holds(user, (tx, vault) -> DAO.addDone(tx, vault, 2)));
        assertEquals(new RunningRelock(Optional.empty(), 2, 0, false), running(user));

        vaults.holds(user, (tx, vault) -> DAO.moveTestPlace(tx, vault, row));
        assertTrue(vaults.holds(user, DAO::stop));
        assertEquals(new RunningRelock(Optional.empty(), 2, 0, false), running(user));

        vaults.holds(user, (tx, vault) -> DAO.moveTestPlace(tx, vault, row));
        assertTrue(vaults.holds(user, KeyChangeDaoTest::deleteOldKey));
        assertTrue(vaults.holds(user, DAO::finishRelock));
        assertEquals(Optional.empty(), vaults.with(user, DAO::running));
        assertFalse(vaults.holds(user, (tx, vault) -> DAO.moveTestPlace(tx, vault, row)));
        assertFalse(vaults.holds(user, DAO::stop));
    }

    private static RunningRelock running(String user) {
        return vaults.with(user, DAO::running).orElseThrow();
    }

    /** A stop has its own alarm. But after it, the change can fail for days without a new stop. */
    @Test
    void aChangeIsLateAfterADayWithoutAStop() {
        String user = vaults.add();
        start(user, KeyChangeKind.RELOCK);
        assertFalse(running(user).isLate());
        aDayLater(user, "started_at");
        assertTrue(running(user).isLate());

        vaults.with(user, DAO::stop);
        assertFalse(running(user).isLate());
        aDayLater(user, "stopped_at");
        assertTrue(running(user).isLate());
    }

    private static void aDayLater(String user, String column) {
        String sql =
                "UPDATE vault.key_change SET %1$s = %1$s - interval '25 hours'".formatted(column);
        int changed = vaults.asUser(user, tx -> tx.update(sql, Binder.NONE));
        assertEquals(1, changed);
    }

    @Test
    void aReencryptDoesNotEndWithTheRelock() {
        String user = vaults.add();
        start(user, KeyChangeKind.REENCRYPT);

        assertFalse(vaults.holds(user, DAO::finishRelock));
        assertEquals(
                KeyChangeState.KEY_CHANGED, vaults.with(user, DAO::newest).orElseThrow().state());
    }

    /** User B holds the proof of the vault of A, which no code can really do. */
    @Test
    void theVaultOfAnotherUserIsRefused() {
        String a = vaults.add();
        String b = vaults.add();
        VaultRef vaultOfA = vaults.asUser(a, TestVaults::raiseEpoch);

        assertRefused(
                ErrorCode.INTERNAL_ERROR, () -> vaults.asUser(b, tx -> keepOldKey(tx, vaultOfA)));
        assertRefused(
                ErrorCode.INTERNAL_ERROR,
                () -> vaults.asUser(b, tx -> start(tx, vaultOfA, KeyChangeKind.RELOCK)));

        vaults.asUser(a, tx -> start(tx, keepOldKey(tx, vaultOfA), KeyChangeKind.RELOCK));
        assertEquals(Optional.empty(), vaults.asUser(b, tx -> DAO.newest(tx, vaultOfA)));
        assertEquals(List.of(), vaults.asUser(b, tx -> DAO.oldKeys(tx, vaultOfA)));
        assertFalse(vaults.holds(b, vaultOfA, (tx, vault) -> DAO.addDone(tx, vault, 1)));
        assertFalse(vaults.holds(b, vaultOfA, KeyChangeDaoTest::deleteOldKey));
        assertFalse(vaults.holds(b, vaultOfA, (tx, vault) -> DAO.finishRelock(tx, vault)));
        assertFalse(vaults.holds(b, vaultOfA, (tx, vault) -> DAO.stop(tx, vault)));
        assertFalse(
                vaults.holds(
                        b,
                        vaultOfA,
                        (tx, vault) -> DAO.moveTestPlace(tx, vault, UUID.randomUUID())));
        assertEquals(Optional.empty(), vaults.asUser(b, tx -> DAO.running(tx, vaultOfA)));
        assertChange(a, KeyChangeState.KEY_CHANGED, 0);
    }

    private static boolean deleteOldKey(Tx tx, VaultRef vault) {
        return DAO.deleteOldKey(tx, vault, 0);
    }

    /** The database part of step 1 (docs/spec/01, section 16.1). */
    private static void start(String user, KeyChangeKind kind) {
        vaults.asUser(
                user,
                tx -> {
                    VaultRef vault = TestVaults.raiseEpoch(tx);
                    keepOldKey(tx, vault);
                    return start(tx, vault, kind);
                });
    }

    private static VaultRef start(Tx tx, VaultRef vault, KeyChangeKind kind) {
        DAO.start(tx, vault, kind, 3);
        return vault;
    }

    private static VaultRef keepOldKey(Tx tx, VaultRef vault) {
        DAO.keepOldKey(tx, vault, OLD_KEY);
        return vault;
    }

    private static void assertRefused(ErrorCode code, Executable call) {
        assertEquals(code, assertThrows(Refusal.class, call).code());
    }

    private static void assertChange(String user, KeyChangeState state, long doneRows) {
        KeyChange change = vaults.with(user, DAO::newest).orElseThrow();
        assertEquals(2, change.newEpoch());
        assertEquals(KeyChangeKind.RELOCK, change.kind());
        assertEquals(state, change.state());
        assertEquals(doneRows, change.doneRows());
        assertEquals(3, change.totalRows());
        assertEquals(state == KeyChangeState.DONE, change.finishedAt().isPresent());
    }
}
