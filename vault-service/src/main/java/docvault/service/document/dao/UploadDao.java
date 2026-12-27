package docvault.service.document.dao;

import docvault.service.db.ChangeKind;
import docvault.service.db.Tx;
import docvault.service.document.LockedUpload;
import docvault.service.document.UploadId;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The table vault.upload (docs/spec/02, sections 5 and 6.7). It moves closed bytes and opens
 * nothing. The service writes and deletes the data key of a version in the same transaction.
 */
@Singleton
public class UploadDao {

    private static final String ADD =
            "INSERT INTO vault.upload (id, vault_id, locked_content) VALUES (?, ?, ?)";

    private static final String SELECT =
            """
            SELECT u.id, u.version, u.created_at, u.locked_content, k.locked_key, k.epoch
              FROM vault.upload u
              LEFT JOIN vault.data_key k
                ON k.vault_id = u.vault_id AND k.record_type = 'upload' AND k.record_id = u.id
               AND k.part = 'content' AND k.version = u.version
             WHERE u.vault_id = ?
            """;

    private static final String ONE = SELECT + " AND u.id = ?";

    private static final String SOME = SELECT + " AND u.id = ANY(?)";

    private static final String ALL = SELECT + " ORDER BY u.created_at DESC, u.id";

    private static final String UPDATE =
            """
            UPDATE vault.upload
               SET version = version + 1, locked_content = ?, updated_at = now()
             WHERE vault_id = ? AND id = ? AND version = ?
            """;

    private static final String DELETE =
            "DELETE FROM vault.upload WHERE vault_id = ? AND id = ? RETURNING version";

    /** Adds an upload with the version 1. */
    public void add(Tx tx, VaultRef vault, UploadId id, byte[] lockedContent) {
        tx.update(
                ADD,
                statement -> {
                    statement.setObject(1, id.value());
                    statement.setObject(2, vault.id().value());
                    statement.setBytes(3, lockedContent);
                });
        tx.changed(ChangeKind.UPLOAD, id.value(), 1);
    }

    public Optional<LockedUpload> one(Tx tx, VaultRef vault, UploadId id) {
        return tx.one(
                ONE,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, id.value());
                },
                UploadDao::read);
    }

    /** All uploads of the vault, the newest first. */
    public List<LockedUpload> all(Tx tx, VaultRef vault) {
        return tx.list(
                ALL, statement -> statement.setObject(1, vault.id().value()), UploadDao::read);
    }

    /** Those of these uploads that the vault has, in no order. */
    public List<LockedUpload> some(Tx tx, VaultRef vault, List<UploadId> ids) {
        Object[] values = ids.stream().map(UploadId::value).toArray();
        return tx.list(
                SOME,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setArray(2, statement.getConnection().createArrayOf("uuid", values));
                },
                UploadDao::read);
    }

    /**
     * Writes the next version. Refuses with {@code not_found} when the vault has no such upload,
     * and with {@code version_conflict} when it has another version now.
     *
     * @param version the one that the caller read
     */
    public void update(Tx tx, VaultRef vault, UploadId id, int version, byte[] lockedContent) {
        int changed =
                tx.update(
                        UPDATE,
                        statement -> {
                            statement.setBytes(1, lockedContent);
                            statement.setObject(2, vault.id().value());
                            statement.setObject(3, id.value());
                            statement.setInt(4, version);
                        });
        if (changed == 0) {
            throw new Refusal(
                    one(tx, vault, id).isPresent()
                            ? ErrorCode.VERSION_CONFLICT
                            : ErrorCode.NOT_FOUND);
        }
        tx.changed(ChangeKind.UPLOAD, id.value(), version + 1);
    }

    /**
     * Its data keys and its file in S3 stay. The caller deletes its documents before: the database
     * would delete them too, but then no browser hears of them.
     */
    public boolean delete(Tx tx, VaultRef vault, UploadId id) {
        Optional<Integer> last =
                tx.one(
                        DELETE,
                        statement -> {
                            statement.setObject(1, vault.id().value());
                            statement.setObject(2, id.value());
                        },
                        row -> row.getInt("version"));
        last.ifPresent(version -> tx.changed(ChangeKind.UPLOAD, id.value(), version));
        return last.isPresent();
    }

    /** A lost key does not stop a list here. The one who opens the upload sees it. */
    private static LockedUpload read(ResultSet row) throws SQLException {
        return new LockedUpload(
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                new LockedRecord(
                        row.getObject("id", UUID.class),
                        row.getInt("version"),
                        row.getBytes("locked_content"),
                        row.getBytes("locked_key"),
                        row.getInt("epoch")));
    }
}
