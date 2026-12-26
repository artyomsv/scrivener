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

/** The deletion of rows in vault.upload and vault.document (docs/spec/02, section 14.1). */
@Singleton
public class RowDeletionDao {

    private static final String LOCK_UPLOAD =
            "SELECT id FROM vault.upload WHERE vault_id = ? AND id = ? FOR UPDATE";

    private static final String UPLOAD_OF =
            "SELECT upload_id FROM vault.document WHERE vault_id = ? AND id = ?";

    private static final String DOCUMENTS_OF =
            "SELECT id FROM vault.document WHERE vault_id = ? AND upload_id = ?";

    private static final String DELETE_DOCUMENT =
            "DELETE FROM vault.document WHERE vault_id = ? AND id = ?";

    /** The foreign key deletes the documents of the upload. */
    private static final String DELETE_UPLOAD =
            "DELETE FROM vault.upload WHERE vault_id = ? AND id = ?";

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

    public List<UUID> documentsOf(Tx tx, VaultRef vault, UploadId upload) {
        return tx.list(
                DOCUMENTS_OF, of(vault, upload.value()), row -> row.getObject(1, UUID.class));
    }

    public void deleteDocument(Tx tx, VaultRef vault, DocumentId document) {
        tx.update(DELETE_DOCUMENT, of(vault, document.value()));
    }

    public void deleteUpload(Tx tx, VaultRef vault, UploadId upload) {
        tx.update(DELETE_UPLOAD, of(vault, upload.value()));
    }

    private static Binder of(VaultRef vault, UUID id) {
        return statement -> {
            statement.setObject(1, vault.id().value());
            statement.setObject(2, id);
        };
    }
}
