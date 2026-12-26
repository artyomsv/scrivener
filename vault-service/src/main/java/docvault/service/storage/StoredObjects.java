package docvault.service.storage;

import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.PaddingFrame;
import docvault.crypto.Suite1;
import docvault.service.db.Sql;
import docvault.service.session.OpenVaults;
import docvault.service.session.SessionName;
import docvault.service.storage.dao.ObjectPurgeDao;
import docvault.service.storage.dao.StoredObjectDao;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.DataKeys;
import docvault.service.vault.VaultId;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.io.UncheckedIOException;
import java.util.UUID;

/**
 * Writes and opens the locked files of a vault (docs/spec/02, section 12.2). No transaction is open
 * and no vault is in use while a file is on its way. So a slow line holds no connection, and a lock
 * of the vault does not wait for it.
 *
 * <p>It is no bean yet: the first path that stores a file makes it, with the settings of the
 * storage.
 */
public final class StoredObjects {

    private static final Suite1 SUITE = new Suite1();

    /** What the first byte of a new file is. */
    private static final int FORMAT_VERSION = 1;

    private record Found(StoredObject object, KeyBytes key) {}

    private final Sql sql;
    private final OpenVaults vaults;
    private final ObjectStore store;
    private final DataKeys keys;
    private final StoredObjectDao objects;
    private final ObjectPurgeDao purge;

    public StoredObjects(
            Sql sql,
            OpenVaults vaults,
            ObjectStore store,
            DataKeys keys,
            StoredObjectDao objects,
            ObjectPurgeDao purge) {
        this.sql = sql;
        this.vaults = vaults;
        this.store = store;
        this.keys = keys;
        this.objects = objects;
        this.purge = purge;
    }

    /**
     * Stores a new file for a request. Each try is a new file with a new name. When it fails, the
     * file cannot be opened and will be deleted. When the process ends in the middle, the row stays
     * in WRITING, and the purge finds it by its age (L18).
     *
     * @param content is read once and stays open
     * @param owner writes the record that names the file
     * @throws ObjectStoreException only with {@link StoreFault#SOURCE_BROKEN}: the content broke or
     *     has another size. The caller knows what this means. Each other fault is a {@link Refusal}
     */
    public ObjectId write(
            VaultId vault,
            SessionName session,
            NewObject file,
            InputStream content,
            OwnerWork owner) {
        StoredObject row =
                new StoredObject(
                        new ObjectId(UUID.randomUUID()),
                        ObjectName.random(),
                        file.kind(),
                        file.ownerId(),
                        PaddingFrame.sizeFor(file.contentBytes()),
                        FORMAT_VERSION);
        vaults.withVault(
                vault,
                session,
                (tx, ref, open) -> {
                    objects.add(tx, ref, row);
                    return row;
                });
        try (KeyBytes key = KeyBytes.random()) {
            send(vault, row, file.contentBytes(), content, key);
            finish(vault, session, row.id(), key, owner);
            return row.id();
        } catch (RuntimeException | Error failure) {
            giveUp(row.id(), failure);
            throw failure;
        }
    }

    private void send(
            VaultId vault, StoredObject row, long contentBytes, InputStream content, KeyBytes key) {
        try {
            InputStream locked =
                    new LockingInputStream(content, contentBytes, key, context(vault, row.id()));
            store.put(row.name(), LockingInputStream.sizeFor(contentBytes), locked);
        } catch (ObjectStoreException e) {
            if (e.fault() == StoreFault.SOURCE_BROKEN) {
                throw e;
            }
            throw refusal(ErrorCode.SERVICE_UNAVAILABLE, e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * The vault is looked up again, because it can be closed by now or have a new key. The data key
     * is locked only here, so it always has the epoch of this moment.
     */
    private void finish(
            VaultId vault, SessionName session, ObjectId id, KeyBytes key, OwnerWork owner) {
        vaults.withVault(
                vault,
                session,
                (tx, ref, open) -> {
                    if (!objects.setStored(tx, ref, id)) {
                        // The purge took the row, so the file is gone or will go.
                        throw new Refusal(ErrorCode.SERVICE_UNAVAILABLE);
                    }
                    DataKeyName name = StoredObjectDao.keyName(id);
                    keys.add(tx, ref, name, open.lockDataKey(name, key));
                    owner.in(tx, ref, open, id);
                    return id;
                });
    }

    /** With the worker role, because the vault can be closed by now. The first failure counts. */
    private void giveUp(ObjectId id, Throwable failure) {
        try {
            sql.asWorker(tx -> purge.giveUp(tx, id));
        } catch (RuntimeException e) {
            failure.addSuppressed(e);
        }
    }

    /**
     * Opens a file for a request. A lock after this does not stop the stream. The caller closes it.
     * A damaged part is an IOException while reading, and the last byte comes only when the whole
     * file was right. A fault of S3 while reading is an {@link ObjectStoreException}.
     */
    public InputStream open(VaultId vault, SessionName session, ObjectId id) {
        Found found =
                vaults.withVault(
                        vault,
                        session,
                        (tx, ref, open) ->
                                objects.stored(tx, ref, id)
                                        .map(row ->
                                                new Found(
                                                        row.object(), open.openDataKey(row.key())))
                                        .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND)));
        try (KeyBytes key = found.key()) {
            return content(vault, found.object(), key);
        } catch (ObjectStoreException e) {
            throw refusal(ErrorCode.SERVICE_UNAVAILABLE, e);
        } catch (NotOpened | IOException e) {
            throw refusal(ErrorCode.INTERNAL_ERROR, e);
        }
    }

    private InputStream content(VaultId vault, StoredObject row, KeyBytes key)
            throws NotOpened, IOException {
        InputStream locked = store.open(row.name(), SUITE.lockedStreamSize(row.paddedBytes()));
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

    /** The row and the file must name the same format version (docs/spec/02, section 10). */
    private static void requireFormat(PushbackInputStream file, int formatVersion)
            throws IOException {
        int first = file.read();
        if (first != formatVersion) {
            throw new IOException("the file has another format version than its row");
        }
        file.unread(first);
    }

    private static LockContext context(VaultId vault, ObjectId id) {
        DataKeyName name = StoredObjectDao.keyName(id);
        return new LockContext.Content(
                vault.value(), name.recordType(), name.recordId(), name.part(), name.version());
    }

    private static Refusal refusal(ErrorCode code, Exception cause) {
        Refusal refusal = new Refusal(code);
        refusal.initCause(cause);
        return refusal;
    }
}
