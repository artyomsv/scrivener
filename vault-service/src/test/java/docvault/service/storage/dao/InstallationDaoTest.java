package docvault.service.storage.dao;

import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.storage.ObjectId;
import docvault.service.storage.ObjectKind;
import docvault.service.storage.ObjectName;
import docvault.service.storage.StoredObject;
import docvault.service.vault.dao.TestVaults;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The worker role sees the files of all users. FirstStartTest has the other answer: it starts the
 * service with an empty database of its own.
 */
@Covers("NFR-55")
class InstallationDaoTest {

    @Test
    void aFileOfAnyVaultCounts() {
        try (TestVaults vaults = new TestVaults()) {
            String user = vaults.add();
            StoredObject file =
                    new StoredObject(
                            new ObjectId(UUID.randomUUID()),
                            ObjectName.random(),
                            ObjectKind.UPLOAD_FILE,
                            UUID.randomUUID(),
                            256,
                            1);
            vaults.with(
                    user,
                    (tx, vault) -> {
                        new StoredObjectDao().add(tx, vault, file);
                        return file;
                    });

            assertTrue(vaults.asWorker(new InstallationDao()::hasFiles));
        }
    }
}
