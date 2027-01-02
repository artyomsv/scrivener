package docvault.service.storage;

import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.PaddingFrame;
import docvault.service.db.Tx;
import docvault.service.storage.dao.StoredObjectDao;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.TestKeys;
import docvault.service.vault.dao.VaultRef;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.UUID;

/** A complete file in a made-up vault, without a request that sends it. */
public final class StoredFiles {

    private StoredFiles() {}

    /** The vault of {@link TestKeys} opens it. */
    public static ObjectId add(
            Tx tx, VaultRef vault, ObjectStore store, UUID upload, byte[] content) {
        StoredObject row =
                new StoredObject(
                        new ObjectId(UUID.randomUUID()),
                        ObjectName.random(),
                        ObjectKind.UPLOAD_FILE,
                        upload,
                        PaddingFrame.sizeFor(content.length),
                        1);
        StoredObjectDao objects = new StoredObjectDao();
        objects.add(tx, vault, row);
        objects.setStored(tx, vault, row.id());
        DataKeyName name = StoredObjectDao.keyName(row.id());
        LockContext context =
                new LockContext.Content(
                        vault.id().value(),
                        name.recordType(),
                        name.recordId(),
                        name.part(),
                        name.version());
        try (KeyBytes key = KeyBytes.random()) {
            TestKeys.addDataKey(tx, vault, name, key);
            store.put(
                    row.name(),
                    LockingInputStream.sizeFor(content.length),
                    new LockingInputStream(
                            new ByteArrayInputStream(content), content.length, key, context));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return row.id();
    }
}
