package docvault.service.document.dao;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.document.DocumentId;
import docvault.service.document.UploadId;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Which rows go together with an upload or a document (docs/spec/02, section 14.1). */
@Singleton
public class RowDeletionDao {

    private static final String LOCK_UPLOAD =
            "SELECT id FROM vault.upload WHERE vault_id = ? AND id = ? FOR UPDATE";

    private static final String VERSION_OF_UPLOAD =
            "SELECT version FROM vault.upload WHERE vault_id = ? AND id = ?";

    private static final String VERSION_OF_DOCUMENT =
            "SELECT version FROM vault.document WHERE vault_id = ? AND id = ?";

    private static final String UPLOAD_OF =
            "SELECT upload_id FROM vault.document WHERE vault_id = ? AND id = ?";

    private static final String DOCUMENTS_OF =
            "SELECT id FROM vault.document WHERE vault_id = ? AND upload_id = ? ORDER BY id LIMIT 2"
                    + " FOR UPDATE";

    private static final String VALUE_SETS_OF =
            "SELECT id FROM vault.value_set WHERE vault_id = ? AND document_id = ANY(?)";

    /** Planted: holds the vault. */
    public static void holdPlanted(Tx tx) {
        tx.list(
                "SELECT id FROM vault.vault FOR NO KEY UPDATE",
                Binder.NONE,
                row -> row.getString(1));
    }

    /** The version alone, so a damaged upload has one too. Empty when it is not in the vault. */
    public Optional<Integer> versionOf(Tx tx, VaultRef vault, UploadId upload) {
        return tx.one(VERSION_OF_UPLOAD, of(vault, upload.value()), row -> row.getInt(1));
    }

    /** The same for a document. */
    public Optional<Integer> versionOf(Tx tx, VaultRef vault, DocumentId document) {
        return tx.one(VERSION_OF_DOCUMENT, of(vault, document.value()), row -> row.getInt(1));
    }

    /** Until the end of the transaction nobody changes the upload or adds a document to it. */
    public void lockUpload(Tx tx, VaultRef vault, UploadId upload) {
        tx.list(LOCK_UPLOAD, of(vault, upload.value()), row -> row.getObject(1, UUID.class));
    }

    /** Empty when the vault has no such document. */
    public Optional<UploadId> uploadOf(Tx tx, VaultRef vault, DocumentId document) {
        return tx.one(
                UPLOAD_OF,
                of(vault, document.value()),
                row -> new UploadId(row.getObject(1, UUID.class)));
    }

    /**
     * Until the end of the transaction nobody adds values to one of them. Else the data key of the
     * new values would stay.
     */
    public List<UUID> documentsOf(Tx tx, VaultRef vault, UploadId upload) {
        return tx.list(
                DOCUMENTS_OF, of(vault, upload.value()), row -> row.getObject(1, UUID.class));
    }

    /** All versions of the values of these documents. */
    public List<UUID> valueSetsOf(Tx tx, VaultRef vault, List<UUID> documents) {
        return tx.list(
                VALUE_SETS_OF,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setArray(
                            2,
                            statement.getConnection().createArrayOf("uuid", documents.toArray()));
                },
                row -> row.getObject(1, UUID.class));
    }

    private static Binder of(VaultRef vault, UUID id) {
        return statement -> {
            statement.setObject(1, vault.id().value());
            statement.setObject(2, id);
        };
    }
}
