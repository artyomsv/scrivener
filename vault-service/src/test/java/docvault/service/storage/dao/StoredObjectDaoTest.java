package docvault.service.storage.dao;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Tx;
import docvault.service.storage.KeyedObject;
import docvault.service.storage.ObjectId;
import docvault.service.storage.ObjectKind;
import docvault.service.storage.ObjectName;
import docvault.service.storage.StoredObject;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** T-ISO-06 for a DAO: no file of another user. Also the ways from one state to the next. */
@Covers("NFR-12")
class StoredObjectDaoTest {

    private static final StoredObjectDao DAO = new StoredObjectDao();
    private static final ObjectPurgeDao PURGE = new ObjectPurgeDao();
    private static final DataKeyDao KEYS = new DataKeyDao();
    private static final byte[] KEY = {1, 2};

    private static final String STATE =
            """
            SELECT concat_ws(' ', state, stored_at = now(), delete_after = now())
              FROM vault.stored_object WHERE id = ?
            """;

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
    void eachKindHasAnOwnerThatTheTableKnows() {
        String user = vaults.add();
        for (ObjectKind kind : ObjectKind.values()) {
            StoredObject added = add(user, kind);
            assertTrue(store(user, added.id()));

            KeyedObject found =
                    vaults.with(user, (tx, vault) -> DAO.stored(tx, vault, added.id()))
                            .orElseThrow();

            assertEquals(added, found.object());
            assertEquals(StoredObjectDao.keyName(added.id()), found.key().name());
            assertEquals(1, found.key().epoch());
            assertArrayEquals(KEY, found.key().lockedKey());
        }
    }

    @Test
    void onlyAFileThatIsWrittenCanBecomeCompleteOrBeGivenUp() {
        String user = vaults.add();
        ObjectId complete = add(user, ObjectKind.UPLOAD_FILE).id();
        ObjectId broken = add(user, ObjectKind.UPLOAD_FILE).id();
        assertFalse(isStored(user, complete));

        assertTrue(store(user, complete));
        assertTrue(giveUp(broken));

        for (ObjectId id : List.of(complete, broken)) {
            assertFalse(giveUp(id));
            assertFalse(vaults.holds(user, (tx, vault) -> DAO.setStored(tx, vault, id)));
        }
        assertTrue(isStored(user, complete));
        assertFalse(isStored(user, broken));
        assertFalse(giveUp(new ObjectId(UUID.randomUUID())));
    }

    @Test
    void eachStateHasItsTime() {
        String user = vaults.add();
        ObjectId complete = add(user, ObjectKind.UPLOAD_FILE).id();
        ObjectId broken = add(user, ObjectKind.UPLOAD_FILE).id();

        assertEquals(
                "STORED t",
                vaults.with(
                        user,
                        (tx, vault) -> {
                            DAO.setStored(tx, vault, complete);
                            return state(tx, complete);
                        }));
        assertEquals(
                "DELETE_PENDING f",
                vaults.asWorker(tx -> {
                    PURGE.giveUp(tx, broken, Duration.ofMinutes(1));
                    return state(tx, broken);
                }));
    }

    /** A lost key is a fault. The user must not hear that the file does not exist. */
    @Test
    void aCompleteFileWithoutItsKeyIsAFault() {
        String user = vaults.add();
        ObjectId id = add(user, ObjectKind.UPLOAD_FILE).id();
        assertTrue(vaults.holds(user, (tx, vault) -> DAO.setStored(tx, vault, id)));

        assertThrows(IllegalStateException.class, () -> isStored(user, id));
    }

    /** User B holds the proof of the vault of A, which no code can really do. */
    @Test
    void theVaultOfAnotherUserIsRefused() {
        String a = vaults.add();
        String b = vaults.add();
        ObjectId writing = add(a, ObjectKind.UPLOAD_FILE).id();
        ObjectId complete = add(a, ObjectKind.UPLOAD_FILE).id();
        assertTrue(store(a, complete));
        VaultRef vaultOfA = vaults.load(a);

        assertFalse(vaults.holds(b, vaultOfA, (tx, vault) -> DAO.setStored(tx, vault, writing)));
        assertFalse(
                vaults.holds(
                        b, vaultOfA, (tx, vault) -> DAO.stored(tx, vault, complete).isPresent()));
        Refusal refusal =
                assertThrows(
                        Refusal.class,
                        () ->
                                vaults.holds(
                                        b,
                                        vaultOfA,
                                        (tx, vault) -> {
                                            DAO.add(tx, vault, file(ObjectKind.UPLOAD_FILE));
                                            return true;
                                        }));
        assertEquals(ErrorCode.INTERNAL_ERROR, refusal.code());

        // The own vault with the ID of the other user: the filter of the DAO holds too.
        assertFalse(isStored(b, complete));
        assertFalse(vaults.holds(b, (tx, vault) -> DAO.setStored(tx, vault, writing)));
        assertTrue(isStored(a, complete));
    }

    private static String state(Tx tx, ObjectId id) {
        return tx.one(
                        STATE,
                        statement -> statement.setObject(1, id.value()),
                        row -> row.getString(1))
                .orElseThrow();
    }

    private static boolean isStored(String user, ObjectId id) {
        return vaults.holds(user, (tx, vault) -> DAO.stored(tx, vault, id).isPresent());
    }

    private static boolean giveUp(ObjectId id) {
        return vaults.asWorker(tx -> PURGE.giveUp(tx, id, Duration.ofMinutes(1)));
    }

    /** With the key, as the last transaction of a write. */
    private static boolean store(String user, ObjectId id) {
        return vaults.holds(
                user,
                (tx, vault) -> {
                    KEYS.add(tx, vault, StoredObjectDao.keyName(id), KEY);
                    return DAO.setStored(tx, vault, id);
                });
    }

    private static StoredObject add(String user, ObjectKind kind) {
        StoredObject file = file(kind);
        vaults.with(
                user,
                (tx, vault) -> {
                    DAO.add(tx, vault, file);
                    return file;
                });
        return file;
    }

    private static StoredObject file(ObjectKind kind) {
        return new StoredObject(
                new ObjectId(UUID.randomUUID()),
                ObjectName.random(),
                kind,
                UUID.randomUUID(),
                256,
                1);
    }
}
