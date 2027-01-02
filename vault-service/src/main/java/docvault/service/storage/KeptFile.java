package docvault.service.storage;

import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.PaddingFrame;
import docvault.crypto.Suite1;
import docvault.service.storage.dao.StoredObjectDao;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.VaultId;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.util.function.Supplier;

/**
 * A complete file with its open data key. It needs no vault any more, so it opens also after a
 * lock. {@link #close()} overwrites the key, and after it the file does not open.
 */
public final class KeptFile implements AutoCloseable {

    private static final Suite1 SUITE = new Suite1();

    private final Supplier<ObjectStore> store;
    private final VaultId vault;
    private final StoredObject row;
    private final KeyBytes key;

    KeptFile(Supplier<ObjectStore> store, VaultId vault, StoredObject row, KeyBytes key) {
        this.store = store;
        this.vault = vault;
        this.row = row;
        this.key = key;
    }

    public ObjectId id() {
        return row.id();
    }

    /**
     * The content. The caller closes it. A damaged part is an IOException while reading, and the
     * last byte comes only when the whole file was right.
     *
     * @throws ObjectStoreException for a fault of S3, here and while reading
     */
    public InputStream open() throws NotOpened, IOException {
        InputStream locked = locked();
        try {
            PushbackInputStream file = new PushbackInputStream(locked);
            requireFormat(file, row.formatVersion());
            return PaddingFrame.unwrap(
                    SUITE.openStream(key, file, context(vault, row.id())), row.paddedBytes());
        } catch (NotOpened | IOException | RuntimeException e) {
            locked.close();
            throw e;
        }
    }

    /** The row knows the exact size. So a longer file is a changed one, and no fault of S3. */
    private InputStream locked() throws IOException {
        try {
            return store.get().open(row.name(), SUITE.lockedStreamSize(row.paddedBytes()));
        } catch (ObjectStoreException e) {
            if (e.fault() == StoreFault.WRONG_BUCKET) {
                throw new IOException("the file is longer than its row says", e);
            }
            throw e;
        }
    }

    /** The row and the file must name the same format version (docs/spec/02, section 10). */
    private static void requireFormat(PushbackInputStream file, int formatVersion)
            throws IOException {
        int first = file.read();
        if (first != formatVersion) {
            throw new IOException("the file has another format version than its row");
        }
        file.unread(first);
    }

    static LockContext context(VaultId vault, ObjectId id) {
        DataKeyName name = StoredObjectDao.keyName(id);
        return new LockContext.Content(
                vault.value(), name.recordType(), name.recordId(), name.part(), name.version());
    }

    @Override
    public void close() {
        key.close();
    }

    @Override
    public String toString() {
        return "KeptFile[]";
    }
}
