package docvault.service.search.dao;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.ContentPart;
import docvault.service.search.LockedSnapshot;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.TwoTransactions;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** T-ISO-06 for a DAO: no snapshot of another user. Also its versions with their keys. */
@Covers("NFR-12")
class IndexSnapshotDaoTest {

    private static final IndexSnapshotDao DAO = new IndexSnapshotDao();
    private static final DataKeyDao KEYS = new DataKeyDao();
    private static final long SIZE = 256;

    /** The size of a snapshot can be larger than an INT. */
    private static final long NEXT_SIZE = 1L << 32;

    private static final byte[] CONTENT = {1, 0};
    private static final byte[] NEXT_CONTENT = {1, 1};
    private static final byte[] KEY = {1, 2};
    private static final byte[] NEXT_KEY = {1, 3};

    private static TestVaults vaults;
    private static TwoTransactions two;

    private String user;

    @BeforeAll
    static void connect() {
        vaults = new TestVaults();
        two = new TwoTransactions(vaults);
    }

    @AfterAll
    static void close() {
        two.close();
        vaults.close();
    }

    @BeforeEach
    void addUser() {
        user = vaults.add();
    }

    @Test
    void theSnapshotComesBackWithTheKeyOfItsVersion() {
        assertEquals(Optional.empty(), one(user));
        assertFalse(update(user, 1));
        addWithKey(user);
        assertSnapshot(1, SIZE, CONTENT, KEY);

        // The old key is still there, as for a moment in the transaction of a save.
        assertTrue(update(user, 1));
        addKey(user, 2, NEXT_KEY);
        assertSnapshot(2, NEXT_SIZE, NEXT_CONTENT, NEXT_KEY);
    }

    @Test
    void anOldVersionChangesNothing() {
        addWithKey(user);
        assertTrue(update(user, 1));
        addKey(user, 2, NEXT_KEY);

        for (int version : new int[] {0, 1, 3}) {
            assertFalse(
                    vaults.holds(
                            user, (tx, vault) -> DAO.update(tx, vault, version, SIZE, CONTENT)));
        }

        assertSnapshot(2, NEXT_SIZE, NEXT_CONTENT, NEXT_KEY);
    }

    /** Both have started from the version 1. The second one waits, and then its version is old. */
    @Test
    void ofTwoWritersWithTheSameVersionOneIsRefused() throws Exception {
        addWithKey(user);
        addKey(user, 2, NEXT_KEY);

        assertFalse(
                two.secondWaits(
                        user,
                        (tx, vault) -> DAO.update(tx, vault, 1, NEXT_SIZE, NEXT_CONTENT),
                        (tx, vault) -> DAO.update(tx, vault, 1, SIZE, CONTENT)));

        assertSnapshot(2, NEXT_SIZE, NEXT_CONTENT, NEXT_KEY);
    }

    @Test
    void ofTwoFirstSnapshotsOneIsRefused() throws Exception {
        addKey(user, 1, KEY);

        assertFalse(
                two.secondWaits(
                        user,
                        (tx, vault) -> DAO.add(tx, vault, SIZE, CONTENT),
                        (tx, vault) -> DAO.add(tx, vault, NEXT_SIZE, NEXT_CONTENT)));

        assertFalse(add(user));
        assertSnapshot(1, SIZE, CONTENT, KEY);
    }

    @Test
    void aDeletedSnapshotIsGoneAndANewOneStartsAgain() {
        addWithKey(user);
        assertTrue(update(user, 1));

        assertTrue(vaults.holds(user, DAO::delete));
        assertFalse(vaults.holds(user, DAO::delete));
        assertEquals(Optional.empty(), one(user));

        assertTrue(add(user));
        assertSnapshot(1, SIZE, CONTENT, KEY);
    }

    @Test
    void aSnapshotWithoutItsKeyIsAFault() {
        assertTrue(add(user));

        assertThrows(IllegalStateException.class, () -> one(user));
    }

    /** User B holds the proof of the vault of A, which no code can really do. */
    @Test
    void theVaultOfAnotherUserIsRefused() {
        String b = vaults.add();
        addWithKey(user);
        VaultRef vaultOfA = vaults.load(user);
        VaultRef emptyVault = vaults.load(vaults.add());

        assertTrue(vaults.asUser(b, tx -> DAO.one(tx, vaultOfA)).isEmpty());
        assertFalse(
                vaults.holds(
                        b,
                        vaultOfA,
                        (tx, vault) -> DAO.update(tx, vault, 1, NEXT_SIZE, NEXT_CONTENT)));
        assertFalse(vaults.holds(b, vaultOfA, DAO::delete));
        Refusal refusal =
                assertThrows(
                        Refusal.class,
                        () -> vaults.asUser(b, tx -> DAO.add(tx, emptyVault, SIZE, CONTENT)));
        assertEquals(ErrorCode.INTERNAL_ERROR, refusal.code());

        assertSnapshot(1, SIZE, CONTENT, KEY);
        assertEquals(Optional.empty(), one(b));
    }

    private static boolean add(String sub) {
        return vaults.holds(sub, (tx, vault) -> DAO.add(tx, vault, SIZE, CONTENT));
    }

    private static void addWithKey(String sub) {
        assertTrue(add(sub));
        addKey(sub, 1, KEY);
    }

    private static void addKey(String sub, int version, byte[] key) {
        vaults.with(
                sub,
                (tx, vault) -> {
                    KEYS.add(tx, vault, name(vault, version), key);
                    return vault;
                });
    }

    /** The ID of the record is the one of the vault. */
    private static DataKeyName name(VaultRef vault, int version) {
        return new DataKeyName("index_snapshot", vault.id().value(), ContentPart.CONTENT, version);
    }

    private static Optional<LockedSnapshot> one(String sub) {
        return vaults.with(sub, DAO::one);
    }

    private static boolean update(String sub, int version) {
        return vaults.holds(
                sub, (tx, vault) -> DAO.update(tx, vault, version, NEXT_SIZE, NEXT_CONTENT));
    }

    private void assertSnapshot(int version, long size, byte[] content, byte[] key) {
        LockedSnapshot found = one(user).orElseThrow();
        LockedRecord record = found.record();
        assertEquals(size, found.paddedBytes());
        assertEquals(vaults.load(user).id().value(), record.id());
        assertEquals(version, record.version());
        assertArrayEquals(content, record.lockedContent());
        assertArrayEquals(key, record.lockedKey());
        assertEquals(1, record.keyEpoch());
    }
}
