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
import docvault.service.web.PageParams;
import docvault.service.web.Refusal;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
            SELECT d.id, d.upload_id, d.version, d.locked_content, k.locked_key, k.epoch,
                   u.created_at AS uploaded_at,
                   EXISTS (SELECT 1 FROM vault.document o
                            WHERE o.vault_id = d.vault_id AND o.upload_id = d.upload_id
                              AND o.id <> d.id) AS shares_upload
              FROM vault.document d
              JOIN vault.upload u ON u.vault_id = d.vault_id AND u.id = d.upload_id
              LEFT JOIN vault.data_key k
                ON k.vault_id = d.vault_id AND k.record_type = 'document' AND k.record_id = d.id
               AND k.part = 'content' AND k.version = d.version
             WHERE d.vault_id = ?
            """;

    private static final String ONE = SELECT + " AND d.id = ?";

    private static final String OF_UPLOAD =
            SELECT + " AND d.upload_id = ? ORDER BY d.created_at, d.id";

    /** Two documents can have the same time, so the ID is the last part of the order. */
    private static final String PAGE =
            SELECT + " ORDER BY u.created_at DESC, d.id LIMIT ? OFFSET ?";

    private static final String ALL = SELECT + " ORDER BY u.created_at, d.created_at, d.id";

    private static final String IDS_BY_UPLOAD =
            "SELECT id, upload_id FROM vault.document WHERE vault_id = ? ORDER BY created_at, id";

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

    /** A part of all documents of the vault, the newest upload first. */
    public List<LockedDocument> page(Tx tx, VaultRef vault, PageParams params) {
        return tx.list(
                PAGE,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setInt(2, params.limit());
                    statement.setInt(3, params.offset());
                },
                DocumentDao::read);
    }

    /** All documents of the vault, the oldest upload first. L16 limits their number. */
    public List<LockedDocument> all(Tx tx, VaultRef vault) {
        return tx.list(
                ALL, statement -> statement.setObject(1, vault.id().value()), DocumentDao::read);
    }

    /** The IDs of all documents of the vault, in the order of {@link #ofUpload}. */
    public Map<UploadId, List<UUID>> idsByUpload(Tx tx, VaultRef vault) {
        Map<UploadId, List<UUID>> ids = new HashMap<>();
        tx.list(
                        IDS_BY_UPLOAD,
                        statement -> statement.setObject(1, vault.id().value()),
                        row ->
                                Map.entry(
                                        new UploadId(row.getObject("upload_id", UUID.class)),
                                        row.getObject("id", UUID.class)))
                .forEach(row ->
                        ids.computeIfAbsent(row.getKey(), upload -> new ArrayList<>())
                                .add(row.getValue()));
        return ids;
    }

    /** The number of all documents of the vault. */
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

    /** A lost key does not stop a list here. The one who opens the document sees it. */
    private static LockedDocument read(ResultSet row) throws SQLException {
        return new LockedDocument(
                new UploadId(row.getObject("upload_id", UUID.class)),
                row.getObject("uploaded_at", OffsetDateTime.class).toInstant(),
                row.getBoolean("shares_upload"),
                new LockedRecord(
                        row.getObject("id", UUID.class),
                        row.getInt("version"),
                        row.getBytes("locked_content"),
                        row.getBytes("locked_key"),
                        row.getInt("epoch")));
    }
}
