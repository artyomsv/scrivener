package docvault.service.storage.dao;

import docvault.crypto.ContentPart;
import docvault.service.db.Tx;
import docvault.service.storage.KeyedObject;
import docvault.service.storage.ObjectId;
import docvault.service.storage.ObjectKind;
import docvault.service.storage.ObjectName;
import docvault.service.storage.StoredObject;
import docvault.service.storage.WaitingFile;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.LockedDataKey;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The table vault.stored_object for the user of the vault (docs/spec/02, sections 5 and 12.2). The
 * service writes the data key in the transaction of {@link #setStored}.
 */
@Singleton
public class StoredObjectDao {

    /** The state WRITING is the default of the table. */
    private static final String ADD =
            """
            INSERT INTO vault.stored_object
              (id, vault_id, object_name, owner_type, owner_id, kind, padded_bytes, format_version)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SET_STORED =
            """
            UPDATE vault.stored_object SET state = 'STORED', stored_at = now()
             WHERE vault_id = ? AND id = ? AND state = 'WRITING'
            """;

    private static final String SELECT_STORED =
            """
            SELECT o.id, o.object_name, o.kind, o.owner_id, o.padded_bytes, o.format_version,
                   k.id AS key_id, k.epoch, k.locked_key
              FROM vault.stored_object o
              LEFT JOIN vault.data_key k
                ON k.vault_id = o.vault_id AND k.record_type = 'stored_object'
               AND k.record_id = o.id AND k.part = 'content' AND k.version = 1
             WHERE o.vault_id = ? AND o.state = 'STORED'
            """;

    private static final String STORED = SELECT_STORED + " AND o.id = ?";

    private static final String STORED_OF =
            SELECT_STORED + " AND o.id = ANY(?) AND k.id IS NOT NULL";

    private static final String ORIGINAL_BYTES =
            """
            SELECT coalesce(sum(padded_bytes), 0)::bigint FROM vault.stored_object
             WHERE vault_id = ? AND kind = 'UPLOAD_FILE' AND state = 'STORED'
            """;

    /** A file that was never complete has no stored_at. Only one in WRITING has no delete_after. */
    private static final String NEVER_COMPLETE =
            """
            SELECT padded_bytes,
                   greatest(0, ceil(extract(epoch FROM
                     coalesce(delete_after, created_at + make_interval(secs => ?))
                       - now())))::bigint AS seconds
              FROM vault.stored_object
             WHERE vault_id = ? AND kind = 'UPLOAD_FILE' AND stored_at IS NULL
             ORDER BY seconds
            """;

    /** The data key of a file. A file never changes, so it has only one version. */
    public static DataKeyName keyName(ObjectId id) {
        return new DataKeyName("stored_object", id.value(), ContentPart.CONTENT, 1);
    }

    /** Adds the row before its file is written. */
    public void add(Tx tx, VaultRef vault, StoredObject object) {
        tx.update(
                ADD,
                statement -> {
                    statement.setObject(1, object.id().value());
                    statement.setObject(2, vault.id().value());
                    statement.setObject(3, object.name().value());
                    statement.setString(4, object.kind().ownerType());
                    statement.setObject(5, object.ownerId());
                    statement.setString(6, object.kind().name());
                    statement.setLong(7, object.paddedBytes());
                    statement.setInt(8, object.formatVersion());
                });
    }

    /**
     * The file is complete in S3.
     *
     * @return false when nobody writes this file any more, or when it is not in this vault
     */
    public boolean setStored(Tx tx, VaultRef vault, ObjectId id) {
        return tx.update(
                        SET_STORED,
                        statement -> {
                            statement.setObject(1, vault.id().value());
                            statement.setObject(2, id.value());
                        })
                == 1;
    }

    /** A complete file. Empty for one that is still written or will be deleted. */
    public Optional<KeyedObject> stored(Tx tx, VaultRef vault, ObjectId id) {
        return tx.one(
                STORED,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, id.value());
                },
                StoredObjectDao::read);
    }

    /**
     * Those of these files that are complete and have their data key, in no order. Nobody can open
     * one without its key, and here it is missing like one that is gone.
     */
    public List<KeyedObject> storedOf(Tx tx, VaultRef vault, List<ObjectId> ids) {
        Object[] values = ids.stream().map(ObjectId::value).toArray();
        return tx.list(
                STORED_OF,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setArray(2, statement.getConnection().createArrayOf("uuid", values));
                },
                StoredObjectDao::read);
    }

    /** The size of all complete original files of the vault, with their padding. */
    public long originalBytes(Tx tx, VaultRef vault) {
        return tx.one(
                        ORIGINAL_BYTES,
                        statement -> statement.setObject(1, vault.id().value()),
                        row -> row.getLong(1))
                .orElseThrow();
    }

    /**
     * The original files of the vault that were never complete, the first that goes comes first.
     *
     * @param longest a write that is older than this is given up
     */
    public List<WaitingFile> neverComplete(Tx tx, VaultRef vault, Duration longest) {
        return tx.list(
                NEVER_COMPLETE,
                statement -> {
                    statement.setDouble(1, (double) longest.toSeconds());
                    statement.setObject(2, vault.id().value());
                },
                row ->
                        new WaitingFile(
                                row.getLong("padded_bytes"),
                                Duration.ofSeconds(row.getLong("seconds"))));
    }

    /** Nobody can open a file without its key again, so this is a fault and no empty answer. */
    private static KeyedObject read(ResultSet row) throws SQLException {
        byte[] lockedKey = row.getBytes("locked_key");
        if (lockedKey == null) {
            throw new IllegalStateException("a stored file has no data key");
        }
        ObjectId id = new ObjectId(row.getObject("id", UUID.class));
        return new KeyedObject(
                new StoredObject(
                        id,
                        new ObjectName(row.getObject("object_name", UUID.class)),
                        ObjectKind.valueOf(row.getString("kind")),
                        row.getObject("owner_id", UUID.class),
                        row.getLong("padded_bytes"),
                        row.getInt("format_version")),
                new LockedDataKey(
                        row.getObject("key_id", UUID.class),
                        keyName(id),
                        row.getInt("epoch"),
                        lockedKey));
    }
}
