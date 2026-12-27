package docvault.service.document.dao;

import docvault.service.db.Binder;
import docvault.service.db.ChangeKind;
import docvault.service.db.RecordChange;
import docvault.service.db.Tx;
import docvault.service.document.DocumentId;
import docvault.service.document.LockedDocument;
import docvault.service.document.UploadId;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The table vault.document (docs/spec/02, sections 5 and 6.7). It moves closed bytes and opens
 * nothing. The service writes and deletes the data key of a version in the same transaction.
 */
@Singleton
public class DocumentDao {

    private static final String ADD =
            """
            INSERT INTO vault.document (id, vault_id, upload_id, locked_content)
            VALUES (?, ?, ?, ?)
            """;

    private static final String SELECT =
            """
            SELECT d.id, d.upload_id, d.version, d.locked_content, k.locked_key, k.epoch
              FROM vault.document d
              LEFT JOIN vault.data_key k
                ON k.vault_id = d.vault_id AND k.record_type = 'document' AND k.record_id = d.id
               AND k.part = 'content' AND k.version = d.version
             WHERE d.vault_id = ?
            """;

    private static final String ONE = SELECT + " AND d.id = ?";

    private static final String OF_UPLOAD =
            SELECT + " AND d.upload_id = ? ORDER BY d.created_at, d.id";

    private static final String COUNT = "SELECT count(*) FROM vault.document WHERE vault_id = ?";

    /** Statement 13.3 of part 02. */
    private static final String UPDATE =
            """
            UPDATE vault.document
               SET version = version + 1, locked_content = ?, updated_at = now()
             WHERE vault_id = ? AND id = ? AND version = ?
            """;

    private static final String DELETE =
            "DELETE FROM vault.document WHERE vault_id = ? AND id = ? RETURNING id, version";

    private static final String DELETE_OF_UPLOAD =
            "DELETE FROM vault.document WHERE vault_id = ? AND upload_id = ? RETURNING id, version";

    /** Adds a document with the version 1. An upload that is not in this vault is a fault. */
    public void add(Tx tx, VaultRef vault, DocumentId id, UploadId upload, byte[] lockedContent) {
        tx.update(
                ADD,
                statement -> {
                    statement.setObject(1, id.value());
                    statement.setObject(2, vault.id().value());
                    statement.setObject(3, upload.value());
                    statement.setBytes(4, lockedContent);
                });
        tx.changed(ChangeKind.DOCUMENT, id.value(), 1);
    }

    public Optional<LockedDocument> one(Tx tx, VaultRef vault, DocumentId id) {
        return tx.one(
                ONE,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, id.value());
                },
                DocumentDao::read);
    }

    /**
     * All documents of this upload, the first added one first. Those of one transaction have the
     * same time, so their order says nothing: the pages are only in the locked content.
     */
    public List<LockedDocument> ofUpload(Tx tx, VaultRef vault, UploadId upload) {
        return tx.list(
                OF_UPLOAD,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, upload.value());
                },
                DocumentDao::read);
    }

    /** All documents of the vault. */
    public int count(Tx tx, VaultRef vault) {
        return tx.one(
                        COUNT,
                        statement -> statement.setObject(1, vault.id().value()),
                        row -> row.getInt(1))
                .orElseThrow();
    }

    /**
     * Writes the next version. Refuses with {@code not_found} when the vault has no such document,
     * and with {@code version_conflict} when it has another version now.
     *
     * @param version the one that the user saw
     */
    public void update(Tx tx, VaultRef vault, DocumentId id, int version, byte[] lockedContent) {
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
        tx.changed(ChangeKind.DOCUMENT, id.value(), version + 1);
    }

    /** Its data key stays, and its upload too. */
    public boolean delete(Tx tx, VaultRef vault, DocumentId id) {
        return delete(tx, DELETE, vault, id.value()) == 1;
    }

    /** All documents of this upload. Their data keys stay, and the upload too. */
    public void deleteOfUpload(Tx tx, VaultRef vault, UploadId upload) {
        delete(tx, DELETE_OF_UPLOAD, vault, upload.value());
    }

    /** Each deleted document tells the browsers its last version. Gives their number. */
    private static int delete(Tx tx, String sql, VaultRef vault, UUID id) {
        Binder binder =
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, id);
                };
        List<RecordChange> gone =
                tx.list(
                        sql,
                        binder,
                        row ->
                                new RecordChange(
                                        ChangeKind.DOCUMENT,
                                        row.getObject("id", UUID.class),
                                        row.getInt("version")));
        gone.forEach(document -> tx.changed(document.kind(), document.id(), document.version()));
        return gone.size();
    }

    /** Nobody can open a document without its key again, so this is a fault and no empty answer. */
    private static LockedDocument read(ResultSet row) throws SQLException {
        byte[] lockedKey = row.getBytes("locked_key");
        if (lockedKey == null) {
            throw new IllegalStateException("a document has no data key");
        }
        return new LockedDocument(
                new UploadId(row.getObject("upload_id", UUID.class)),
                new LockedRecord(
                        row.getObject("id", UUID.class),
                        row.getInt("version"),
                        row.getBytes("locked_content"),
                        lockedKey,
                        row.getInt("epoch")));
    }
}
