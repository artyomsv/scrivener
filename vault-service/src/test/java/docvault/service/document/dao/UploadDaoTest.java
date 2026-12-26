package docvault.service.document.dao;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.ContentPart;
import docvault.service.document.LockedUpload;
import docvault.service.document.UploadId;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** T-ISO-06 for a DAO: no upload of another user. Also its versions with their keys. */
@Covers("NFR-12")
class UploadDaoTest {

    private static final UploadDao DAO = new UploadDao();
    private static final DataKeyDao KEYS = new DataKeyDao();
    private static final byte[] CONTENT = {1, 0};
    private static final byte[] NEXT_CONTENT = {1, 1};
    private static final byte[] KEY = {1, 2};
    private static final byte[] NEXT_KEY = {1, 3};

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
    void anUploadComesBackWithTheKeyOfItsVersion() {
        String user = vaults.add();
        UploadId id = add(user);
        assertRecord(user, id, 1, CONTENT, KEY);

        // The old key is still there, as for a moment in the transaction of an update.
        update(user, id, 1);
        addKey(user, id, 2, NEXT_KEY);
        assertRecord(user, id, 2, NEXT_CONTENT, NEXT_KEY);
    }

    @Test
    void anOldVersionIsAConflictAndAnUnknownIdIsNotFound() {
        String user = vaults.add();
        UploadId id = add(user);
        update(user, id, 1);
        addKey(user, id, 2, NEXT_KEY);

        for (int version : new int[] {0, 1, 3}) {
            assertRefused(ErrorCode.VERSION_CONFLICT, () -> update(user, id, version));
        }
        UploadId unknown = new UploadId(UUID.randomUUID());
        assertRefused(ErrorCode.NOT_FOUND, () -> update(user, unknown, 1));

        assertRecord(user, id, 2, NEXT_CONTENT, NEXT_KEY);
    }

    @Test
    void aDeletedUploadIsGone() {
        String user = vaults.add();
        UploadId id = add(user);
        UploadId other = add(user);

        assertTrue(delete(user, id));
        assertFalse(delete(user, id));

        assertEquals(Optional.empty(), one(user, id));
        assertRecord(user, other, 1, CONTENT, KEY);
    }

    /** A lost key is a fault. The user must not hear that the upload does not exist. */
    @Test
    void anUploadWithoutItsKeyIsAFault() {
        String user = vaults.add();
        UploadId id = add(user);
        assertTrue(vaults.holds(user, (tx, vault) -> KEYS.delete(tx, vault, name(id, 1))));

        assertThrows(IllegalStateException.class, () -> one(user, id));
    }

    /** User B holds the proof of the vault of A, which no code can really do. */
    @Test
    void theVaultOfAnotherUserIsRefused() {
        String a = vaults.add();
        String b = vaults.add();
        UploadId id = add(a);
        VaultRef vaultOfA = vaults.load(a);
        UploadId planted = new UploadId(UUID.randomUUID());

        assertTrue(vaults.asUser(b, tx -> DAO.one(tx, vaultOfA, id)).isEmpty());
        assertRefused(
                ErrorCode.NOT_FOUND,
                () ->
                        vaults.asUser(
                                b,
                                tx -> {
                                    DAO.update(tx, vaultOfA, id, 1, NEXT_CONTENT);
                                    return id;
                                }));
        assertFalse(vaults.holds(b, vaultOfA, (tx, vault) -> DAO.delete(tx, vault, id)));
        assertRefused(
                ErrorCode.INTERNAL_ERROR,
                () ->
                        vaults.asUser(
                                b,
                                tx -> {
                                    DAO.add(tx, vaultOfA, planted, CONTENT);
                                    return planted;
                                }));

        assertRecord(a, id, 1, CONTENT, KEY);
        assertEquals(Optional.empty(), one(a, planted));
    }

    /** The ID is right, but the vault is the own one. */
    @Test
    void anUploadOfAnotherVaultIsNotFound() {
        String a = vaults.add();
        String b = vaults.add();
        UploadId id = add(a);

        assertEquals(Optional.empty(), one(b, id));
        assertRefused(ErrorCode.NOT_FOUND, () -> update(b, id, 1));
        assertFalse(delete(b, id));

        assertRecord(a, id, 1, CONTENT, KEY);
    }

    private static UploadId add(String user) {
        UploadId id = new UploadId(UUID.randomUUID());
        vaults.with(
                user,
                (tx, vault) -> {
                    DAO.add(tx, vault, id, CONTENT);
                    return id;
                });
        addKey(user, id, 1, KEY);
        return id;
    }

    private static void addKey(String user, UploadId id, int version, byte[] key) {
        vaults.with(
                user,
                (tx, vault) -> {
                    KEYS.add(tx, vault, name(id, version), key);
                    return id;
                });
    }

    private static DataKeyName name(UploadId id, int version) {
        return new DataKeyName("upload", id.value(), ContentPart.CONTENT, version);
    }

    private static Optional<LockedRecord> one(String user, UploadId id) {
        return vaults.with(user, (tx, vault) -> DAO.one(tx, vault, id).map(LockedUpload::record));
    }

    private static void update(String user, UploadId id, int version) {
        vaults.with(
                user,
                (tx, vault) -> {
                    DAO.update(tx, vault, id, version, NEXT_CONTENT);
                    return id;
                });
    }

    private static boolean delete(String user, UploadId id) {
        return vaults.holds(user, (tx, vault) -> DAO.delete(tx, vault, id));
    }

    private static void assertRefused(ErrorCode code, Executable call) {
        assertEquals(code, assertThrows(Refusal.class, call).code());
    }

    private static void assertRecord(
            String user, UploadId id, int version, byte[] content, byte[] key) {
        LockedRecord found = one(user, id).orElseThrow();
        assertEquals(id.value(), found.id());
        assertEquals(version, found.version());
        assertArrayEquals(content, found.lockedContent());
        assertArrayEquals(key, found.lockedKey());
        assertEquals(1, found.keyEpoch());
    }
}
