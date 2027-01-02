package docvault.service.storage;

import docvault.crypto.KeyBytes;
import docvault.crypto.NotOpened;
import docvault.crypto.PaddingFrame;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.session.OpenVault;
import docvault.service.session.OpenVaults;
import docvault.service.session.SessionName;
import docvault.service.storage.dao.ObjectPurgeDao;
import docvault.service.storage.dao.StoredObjectDao;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.DataKeys;
import docvault.service.vault.VaultId;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Writes and opens the locked files of a vault (docs/spec/02, section 12.2). No transaction is open
 * and no vault is in use while a file is on its way. So a slow line holds no connection, and a lock
 * of the vault does not wait for it.
 */
@Singleton
public final class StoredObjects {

    /** What the first byte of a new file is. */
    private static final int FORMAT_VERSION = 1;

    private final Sql sql;
    private final OpenVaults vaults;
    private final Supplier<ObjectStore> store;
    private final Vaults rows;
    private final DataKeys keys;
    private final StoredObjectDao objects;
    private final ObjectPurgeDao purge;
    private final KeyOpening opening;

    /** The start checks open the storage later, so each file asks for it. */
    @Inject
    StoredObjects(
            Sql sql,
            OpenVaults vaults,
            Storage storage,
            Vaults rows,
            DataKeys keys,
            StoredObjectDao objects,
            ObjectPurgeDao purge) {
        this(sql, vaults, storage::files, rows, keys, objects, purge, OpenVault::openDataKey);
    }

    public StoredObjects(
            Sql sql,
            OpenVaults vaults,
            ObjectStore store,
            Vaults rows,
            DataKeys keys,
            StoredObjectDao objects,
            ObjectPurgeDao purge) {
        this(sql, vaults, () -> store, rows, keys, objects, purge, OpenVault::openDataKey);
    }

    StoredObjects(
            Sql sql,
            OpenVaults vaults,
            ObjectStore store,
            Vaults rows,
            DataKeys keys,
            StoredObjectDao objects,
            ObjectPurgeDao purge,
            KeyOpening opening) {
        this(sql, vaults, () -> store, rows, keys, objects, purge, opening);
    }

    private StoredObjects(
            Sql sql,
            OpenVaults vaults,
            Supplier<ObjectStore> store,
            Vaults rows,
            DataKeys keys,
            StoredObjectDao objects,
            ObjectPurgeDao purge,
            KeyOpening opening) {
        this.sql = sql;
        this.vaults = vaults;
        this.store = store;
        this.rows = rows;
        this.keys = keys;
        this.objects = objects;
        this.purge = purge;
        this.opening = opening;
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

    /** For a caller that reads a part of its content before {@link #write}. */
    public void requireStore() {
        try {
            store.get().requireOpen();
        } catch (ObjectStoreException e) {
            throw refusal(ErrorCode.SERVICE_UNAVAILABLE, e);
        }
    }

    private void send(
            VaultId vault, StoredObject row, long contentBytes, InputStream content, KeyBytes key) {
        try {
            InputStream locked =
                    new LockingInputStream(
                            content, contentBytes, key, KeptFile.context(vault, row.id()));
            store.get().put(row.name(), LockingInputStream.sizeFor(contentBytes), locked);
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
     *
     * <p>The row of the vault comes first. The database takes a weak lock on it for each data key,
     * and two ends with this lock that both want the strong one wait for each other (docs/spec/02,
     * rule R4). The file is in S3 by now, so nothing slow happens while the row is held.
     */
    private void finish(
            VaultId vault, SessionName session, ObjectId id, KeyBytes key, OwnerWork owner) {
        vaults.withVault(
                vault,
                session,
                (tx, ref, open) -> {
                    if (!rows.holdRow(tx, ref)) {
                        throw new Refusal(ErrorCode.VAULT_LOCKED);
                    }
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

    /**
     * With the worker role, because the vault can be closed by now. The caller hears only of the
     * first failure, so the log has the second one.
     */
    private void giveUp(ObjectId id, Throwable failure) {
        try {
            sql.asWorker(tx -> purge.giveUp(tx, id, ObjectStore.LONGEST_WRITE));
        } catch (RuntimeException e) {
            failure.addSuppressed(e);
            SafeLog.warn(LogEvent.OBJECT_GIVE_UP_FAILED, e);
        }
    }

    /**
     * Opens a file for a request. A lock after this does not stop the stream. The caller closes it.
     * A damaged part is an IOException while reading, and the last byte comes only when the whole
     * file was right. A fault of S3 while reading is an {@link ObjectStoreException}.
     */
    public InputStream open(VaultId vault, SessionName session, ObjectId id) {
        // The transaction can fail after the key is open, and it can run twice.
        try (KeptFiles opened = new KeptFiles()) {
            vaults.withVault(
                    vault,
                    session,
                    (tx, ref, open) -> {
                        KeyedObject found =
                                objects.stored(tx, ref, id)
                                        .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
                        opened.add(kept(open, found));
                        return id;
                    });
            return opened.of(id).orElseThrow().open();
        } catch (ObjectStoreException e) {
            throw refusal(ErrorCode.SERVICE_UNAVAILABLE, e);
        } catch (NotOpened | IOException e) {
            throw refusal(ErrorCode.INTERNAL_ERROR, e);
        }
    }

    private KeptFile kept(OpenVault open, KeyedObject found) {
        return new KeptFile(store, open.id(), found.object(), opening.open(open, found.key()));
    }

    /**
     * Opens the data keys of these files for a work that goes on after a lock. A file that is not
     * complete any more, or whose data key is lost, is no fault here: the caller asks for each one.
     *
     * @param opened gets the files. The caller closes it, also when this fails
     */
    public void keep(Tx tx, VaultRef ref, OpenVault open, List<ObjectId> ids, KeptFiles opened) {
        for (KeyedObject found : objects.storedOf(tx, ref, ids)) {
            // The vault got a new key after this transaction looked at it. Nothing is lost.
            if (found.key().epoch() > open.epoch()) {
                throw new Refusal(ErrorCode.VAULT_LOCKED);
            }
            try {
                opened.add(kept(open, found));
            } catch (Refusal refusal) {
                // An older build does not know a newer format. Such a file is whole.
                if (!(refusal.getCause() instanceof NotOpened fault
                        && fault.reason() == NotOpened.Reason.NOT_OPENED)) {
                    throw refusal;
                }
            }
        }
    }

    /** True while the own vault has this file with its data key. It needs only the login. */
    public boolean isStored(ObjectId id) {
        return sql.asUser(tx ->
                rows.mine(tx)
                        .filter(ref -> !objects.storedOf(tx, ref, List.of(id)).isEmpty())
                        .isPresent());
    }

    private static Refusal refusal(ErrorCode code, Exception cause) {
        Refusal refusal = new Refusal(code);
        refusal.initCause(cause);
        return refusal;
    }
}
