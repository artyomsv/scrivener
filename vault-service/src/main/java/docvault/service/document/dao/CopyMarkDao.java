package docvault.service.document.dao;

import docvault.service.db.Tx;
import docvault.service.document.DocumentId;
import docvault.service.document.LockedDocument;
import docvault.service.document.LockedUpload;
import docvault.service.document.UploadId;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Many documents and uploads at once, for the marks of the copies (docs/spec/05, section 11.3). A
 * record without its data key comes too, because one damaged record must not stop the deletion of
 * another one.
 */
@Singleton
public class CopyMarkDao {

    private static final String DOCUMENTS =
            """
            SELECT d.id, d.upload_id, d.version, d.locked_content, k.locked_key, k.epoch
              FROM vault.document d
              LEFT JOIN vault.data_key k
                ON k.vault_id = d.vault_id AND k.record_type = 'document' AND k.record_id = d.id
               AND k.part = 'content' AND k.version = d.version
             WHERE d.vault_id = ? AND d.id > ?
             ORDER BY d.id LIMIT ?
            """;

    private static final String UPLOADS =
            """
            SELECT u.id, u.version, u.created_at, u.locked_content, k.locked_key, k.epoch
              FROM vault.upload u
              LEFT JOIN vault.data_key k
                ON k.vault_id = u.vault_id AND k.record_type = 'upload' AND k.record_id = u.id
               AND k.part = 'content' AND k.version = u.version
             WHERE u.vault_id = ? AND u.id = ANY(?)
            """;

    /** The next documents after this ID, in the order of the IDs. */
    public List<LockedDocument> documentsAfter(Tx tx, VaultRef vault, DocumentId last, int most) {
        return tx.list(
                DOCUMENTS,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, last.value());
                    statement.setInt(3, most);
                },
                row ->
                        new LockedDocument(
                                new UploadId(row.getObject("upload_id", UUID.class)), record(row)));
    }

    public List<LockedUpload> uploads(Tx tx, VaultRef vault, List<UploadId> ids) {
        Object[] values = ids.stream().map(UploadId::value).toArray();
        return tx.list(
                UPLOADS,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setArray(2, statement.getConnection().createArrayOf("uuid", values));
                },
                row ->
                        new LockedUpload(
                                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                                record(row)));
    }

    /** The data key is null when it is lost. */
    private static LockedRecord record(ResultSet row) throws SQLException {
        return new LockedRecord(
                row.getObject("id", UUID.class),
                row.getInt("version"),
                row.getBytes("locked_content"),
                row.getBytes("locked_key"),
                row.getInt("epoch"));
    }
}
