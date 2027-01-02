package docvault.service.storage;

import static docvault.service.storage.TestFiles.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.service.db.Binder;
import docvault.service.storage.TestFiles.Owner;
import docvault.service.storage.dao.ObjectPurgeDao;
import docvault.service.storage.dao.StoredObjectDao;
import docvault.service.vault.DataKeys;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.web.ErrorCode;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** T-DOC-20: the files of a part of an export, each with its open data key. */
@Covers("FR-09")
class KeptFilesTest {

    private static final int SIZE = 2_500_000;

    private static final String NEW_VAULT_KEY = "UPDATE vault.vault SET epoch = epoch + 1";
    private static final String NEW_DATA_KEY = "UPDATE vault.data_key SET epoch = epoch + 1";

    private final TestFiles test = new TestFiles();
    private final List<KeyBytes> keys = new ArrayList<>();
    private final KeptFiles kept = new KeptFiles();

    private Owner owner;
    private ObjectId file;
    private StoredObjects files;

    @BeforeEach
    void write() {
        owner = test.owner();
        file = test.write(owner, SIZE);
        files =
                new StoredObjects(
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

    @AfterEach
    void close() {
        kept.close();
        test.close();
    }

    @Test
    void aKeptFileOpensAfterALockAndNotAfterItsEnd() throws Exception {
        keep(List.of(file, new ObjectId(UUID.randomUUID())));
        test.memory.deleteSessions(owner.vault());
        assertRefused(ErrorCode.VAULT_LOCKED, () -> keep(List.of(file)));

        KeptFile opened = kept.of(file).orElseThrow();
        for (int i = 0; i < 2; i++) {
            try (InputStream content = opened.open()) {
                assertEquals(SIZE, content.readAllBytes().length);
            }
        }
        kept.close();

        assertThrows(IllegalStateException.class, opened::open);
        assertEquals(1, keys.size());
        assertThrows(IllegalStateException.class, keys.getFirst()::copy);
    }

    /** Sql repeats the whole work after a collision, so there are two keys. */
    @Test
    void theKeysOfBothTriesAreOverwritten() {
        test.memory.failNextCommit("40001");

        keep(List.of(file));

        assertEquals(2, keys.size());
        assertThrows(IllegalStateException.class, keys.getFirst()::copy);
        kept.close();
        assertThrows(IllegalStateException.class, keys.getLast()::copy);
    }

    /** A key change came after this vault was opened. The file is whole. */
    @Test
    void aNewerVaultKeyIsNoDamagedFile() {
        assertRefused(
                ErrorCode.VAULT_LOCKED,
                () ->
                        test.memory.vaults.withVault(
                                owner.vault().id(),
                                owner.session(),
                                (tx, ref, open) -> {
                                    tx.update(NEW_VAULT_KEY, Binder.NONE);
                                    assertEquals(1, tx.update(NEW_DATA_KEY, Binder.NONE));
                                    files.keep(tx, ref, open, List.of(file), kept);
                                    return true;
                                }));
        assertTrue(kept.of(file).isEmpty());
    }

    private void keep(List<ObjectId> ids) {
        test.memory.vaults.withVault(
                owner.vault().id(),
                owner.session(),
                (tx, ref, open) -> {
                    files.keep(tx, ref, open, ids, kept);
                    return true;
                });
    }
}
