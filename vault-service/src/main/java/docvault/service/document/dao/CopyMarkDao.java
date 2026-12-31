package docvault.service.document.dao;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.document.DocumentId;
import docvault.service.document.LockedPaper;
import docvault.service.document.UploadId;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

/**
 * Many documents at once, for the marks of the copies (docs/spec/05, section 11.3). A document
 * without its data key comes too, because one damaged record must not stop the deletion of another
 * one.
 */
@Singleton
public class CopyMarkDao {

    private static final String SELECT =
            """
            SELECT d.id, d.upload_id, d.version, d.locked_content, k.locked_key, k.epoch
              FROM vault.document d
              LEFT JOIN vault.data_key k
                ON k.vault_id = d.vault_id AND k.record_type = 'document' AND k.record_id = d.id
               AND k.part = 'content' AND k.version = d.version
             WHERE d.vault_id = ?
            """;

    private static final String AFTER = SELECT + " AND d.id > ? ORDER BY d.id LIMIT ?";

    private static final String SOME = SELECT + " AND d.id = ANY(?)";

    private static final String HOLD =
            "SELECT id FROM vault.document WHERE vault_id = ? AND id = ANY(?) ORDER BY id"
                    + " FOR NO KEY UPDATE";

    /** The next documents after this ID, in the order of the IDs. */
    public List<LockedPaper> after(Tx tx, VaultRef vault, DocumentId last, int most) {
        return tx.list(
                AFTER,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, last.value());
                    statement.setInt(3, most);
                },
                CopyMarkDao::read);
    }

    /** Those of these documents that the vault has, in no order. */
    public List<LockedPaper> some(Tx tx, VaultRef vault, List<DocumentId> ids) {
        return tx.list(SOME, of(vault, ids), CopyMarkDao::read);
    }

    /**
     * Holds the rows of these documents until the transaction ends, in the order of their IDs. The
     * caller writes their data keys only after this (docs/spec/02, rule R4). The lock is the one of
     * the write that follows, so it does not wait for a new row that names one of the documents.
     *
     * @return those that the vault has
     */
    public List<DocumentId> hold(Tx tx, VaultRef vault, List<DocumentId> ids) {
        return tx.list(
                HOLD, of(vault, ids), row -> new DocumentId(row.getObject("id", UUID.class)));
    }

    private static Binder of(VaultRef vault, List<DocumentId> ids) {
        Object[] values = ids.stream().map(DocumentId::value).toArray();
        return statement -> {
            statement.setObject(1, vault.id().value());
            statement.setArray(2, statement.getConnection().createArrayOf("uuid", values));
        };
    }

    /** The data key is null when it is lost. */
    private static LockedPaper read(ResultSet row) throws SQLException {
        return new LockedPaper(
                new UploadId(row.getObject("upload_id", UUID.class)),
                new LockedRecord(
                        row.getObject("id", UUID.class),
                        row.getInt("version"),
                        row.getBytes("locked_content"),
                        row.getBytes("locked_key"),
                        row.getInt("epoch")));
    }
}
