package docvault.service.storage;

import static docvault.service.storage.TestFiles.assertRefused;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.service.storage.TestFiles.Owner;
import docvault.service.storage.dao.ObjectPurgeDao;
import docvault.service.storage.dao.StoredObjectDao;
import docvault.service.vault.DataKeys;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Opening a stored file, and everything that must not open. */
@Covers({"FR-21", "NFR-01"})
class StoredObjectReadTest {

    /** Three locked parts, so a fault can be behind the first one. */
    private static final int SIZE = 2_500_000;

    private final TestFiles test = new TestFiles();
    private Owner owner;
    private ObjectId file;

    @BeforeEach
    void write() {
        owner = test.owner();
        file = test.write(owner, SIZE);
    }

    @AfterEach
    void close() {
        test.close();
    }

    /** The answer is the same for a file of another user and for one that never was. */
    @Test
    void aForeignFileIsNotFound() {
        Owner other = test.owner();

        assertRefused(ErrorCode.NOT_FOUND, () -> test.open(other, file));
        assertRefused(ErrorCode.NOT_FOUND, () -> test.open(owner, new ObjectId(UUID.randomUUID())));
        assertRefused(
                ErrorCode.VAULT_LOCKED,
                () -> test.files.open(owner.vault().id(), other.session(), file));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "state = 'WRITING'",
                "state = 'DELETE_PENDING', delete_after = now() + interval '1 day'"
            })
    void aFileThatIsNotCompleteIsNotFound(String change) {
        change(change);

        assertRefused(ErrorCode.NOT_FOUND, () -> test.open(owner, file));
    }

    @Test
    void aClosedVaultOpensNoFile() {
        test.memory.deleteSessions(owner.vault());

        assertRefused(ErrorCode.VAULT_LOCKED, () -> test.open(owner, file));
    }

    /** The key is only in the database, so without its row the file is lost for everybody. */
    @Test
    void aFileWithoutItsDataKeyDoesNotOpen() {
        test.memory.users.holds(
                test.memory.userOf(owner.vault()),
                (tx, vault) -> new DataKeyDao().delete(tx, vault, StoredObjectDao.keyName(file)));

        assertThrows(IllegalStateException.class, () -> test.open(owner, file));
    }

    /** The row and the first byte must name the same format version. */
    @Test
    void anotherFormatVersionDoesNotOpen() {
        change("format_version = 2");
        assertRefused(ErrorCode.INTERNAL_ERROR, () -> test.open(owner, file));

        // Both say 2, and this version knows no such format.
        bytes()[0] = 2;
        assertRefused(ErrorCode.INTERNAL_ERROR, () -> test.open(owner, file));

        change("format_version = 1");
        assertRefused(ErrorCode.INTERNAL_ERROR, () -> test.open(owner, file));

        bytes()[0] = 1;
        assertEquals(SIZE, read().length);
    }

    @Test
    void anEmptyFileDoesNotOpen() {
        test.store.files.replaceAll((name, bytes) -> new byte[0]);

        assertRefused(ErrorCode.INTERNAL_ERROR, () -> test.open(owner, file));
    }

    /** One byte more is a changed file, and no storage that does not answer. */
    @Test
    void aLongerFileDoesNotOpen() {
        test.store.files.replaceAll((name, bytes) -> Arrays.copyOf(bytes, bytes.length + 1));

        Refusal refusal = assertRefused(ErrorCode.INTERNAL_ERROR, () -> test.open(owner, file));

        assertInstanceOf(IOException.class, refusal.getCause());
    }

    @Test
    void aShorterFileBreaksTheStream() throws IOException {
        test.store.files.replaceAll((name, bytes) -> Arrays.copyOf(bytes, bytes.length - 1));

        try (InputStream content = test.open(owner, file)) {
            assertThrows(IOException.class, content::readAllBytes);
        }
    }

    /** Nobody gets a cut or changed content that looks complete. */
    @Test
    void aFaultInTheMiddleOrAtTheEndBreaksTheStream() throws IOException {
        for (int place : new int[] {1_500_000, bytes().length - 1}) {
            bytes()[place]++;
            try (InputStream content = test.open(owner, file)) {
                assertThrows(IOException.class, content::readAllBytes);
            }
            bytes()[place]--;
        }

        assertArrayEquals(new TestText(SIZE).readAllBytes(), read());
    }

    @Test
    void aStorageThatDoesNotAnswerIsNotNow() {
        test.store.fault = Optional.of(StoreFault.UNREACHABLE);

        Refusal refusal =
                assertRefused(ErrorCode.SERVICE_UNAVAILABLE, () -> test.open(owner, file));

        assertInstanceOf(ObjectStoreException.class, refusal.getCause());
    }

    /** The stream needs the vault only for its start. */
    @Test
    void aLockDoesNotStopAStreamThatIsOpen() throws IOException {
        try (InputStream content = test.open(owner, file)) {
            content.skipNBytes(10);
            test.memory.deleteSessions(owner.vault());
            assertRefused(ErrorCode.VAULT_LOCKED, () -> test.open(owner, file));

            assertEquals(SIZE - 10, content.readAllBytes().length);
        }
    }

    /** Such a key would stay in memory until Java uses its place again. */
    @Test
    void theDataKeyIsClosedWhenTheTransactionFails() {
        List<KeyBytes> keys = new ArrayList<>();
        StoredObjects files = keeping(keys);

        // A lost connection. Sql does not try again.
        test.memory.failNextCommit("08006");
        assertRefused(
                ErrorCode.SERVICE_UNAVAILABLE,
                () -> files.open(owner.vault().id(), owner.session(), file));

        assertEquals(1, keys.size());
        assertThrows(IllegalStateException.class, keys.getFirst()::copy);
    }

    /** Sql repeats the whole work after a collision, so there are two keys. */
    @Test
    void theDataKeysOfBothTriesAreClosed() throws IOException {
        List<KeyBytes> keys = new ArrayList<>();
        StoredObjects files = keeping(keys);

        test.memory.failNextCommit("40001");
        try (InputStream content = files.open(owner.vault().id(), owner.session(), file)) {
            assertEquals(SIZE, content.readAllBytes().length);
        }

        assertEquals(2, keys.size());
        for (KeyBytes key : keys) {
            assertThrows(IllegalStateException.class, key::copy);
        }
    }

    /** The service, and each data key that it opens. */
    private StoredObjects keeping(List<KeyBytes> keys) {
        return new StoredObjects(
                test.memory.sql(),
                test.memory.vaults,
                test.store,
                new Vaults(new VaultDao()),
                new DataKeys(new DataKeyDao()),
                new StoredObjectDao(),
                new ObjectPurgeDao(),
                (vault, row) -> {
                    KeyBytes key = vault.openDataKey(row);
                    keys.add(key);
                    return key;
                });
    }

    private byte[] read() {
        try {
            return test.read(owner, file);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    /** The bytes in the storage themselves. */
    private byte[] bytes() {
        return test.store.files.values().iterator().next();
    }

    private void change(String columns) {
        test.memory.change(owner.vault(), "UPDATE vault.stored_object SET " + columns);
    }
}
