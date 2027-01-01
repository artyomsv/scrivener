package docvault.service.document;

import docvault.service.db.Tx;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.RowDeletionDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.storage.FileDeletion;
import docvault.service.storage.ObjectId;
import docvault.service.vault.DataKeys;
import docvault.service.vault.RecordName;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Deletes an upload or a document in the transaction of the caller (docs/spec/02, section 14.1):
 * the data keys, the rows, and the mark on each file. From its end on nobody can open the content.
 * A record that is not there is no fault. It needs no open vault, because it reads no locked
 * column.
 */
@Singleton
public class RowDeletion {

    private final Vaults vaults;
    private final RowDeletionDao rows;
    private final UploadDao uploads;
    private final DocumentDao documents;
    private final FileDeletion files;
    private final DataKeys keys;

    /** L18. No write takes so long, so an older one has no process any more. */
    private final Duration unfinished;

    @Inject
    RowDeletion(
            Vaults vaults,
            RowDeletionDao rows,
            UploadDao uploads,
            DocumentDao documents,
            FileDeletion files,
            DataKeys keys,
            UploadLimits limits) {
        this(vaults, rows, uploads, documents, files, keys, limits.unfinished());
    }

    public RowDeletion(
            Vaults vaults,
            RowDeletionDao rows,
            UploadDao uploads,
            DocumentDao documents,
            FileDeletion files,
            DataKeys keys,
            Duration unfinished) {
        this.vaults = vaults;
        this.rows = rows;
        this.uploads = uploads;
        this.documents = documents;
        this.files = files;
        this.keys = keys;
        this.unfinished = unfinished;
    }

    /**
     * Takes the row of the vault and then the one of the upload, as the end of an upload does
     * (docs/spec/02, rule R4). The caller changes the deletion task after it. A key change holds
     * the vault and many data keys, so without the vault the two could wait for each other. After a
     * new vault key the deletion still goes on: it opens nothing.
     */
    public void lock(Tx tx, VaultRef vault, UploadId upload) {
        if (!docvault.service.log.Trial.is(13)) {
            vaults.holdRow(tx, vault);
        }
        rows.lockUpload(tx, vault, upload);
    }

    /** The same for the upload of this document. */
    public void lock(Tx tx, VaultRef vault, DocumentId document) {
        if (!docvault.service.log.Trial.is(13)) {
            vaults.holdRow(tx, vault);
        }
        rows.uploadOf(tx, vault, document).ifPresent(upload -> rows.lockUpload(tx, vault, upload));
    }

    /** The upload with all its documents. */
    public void delete(Tx tx, VaultRef vault, UploadId upload) {
        lock(tx, vault, upload);
        deleteDocumentKeys(tx, vault, rows.documentsOf(tx, vault, upload));
        deleteKeys(tx, vault, "upload", List.of(upload.value()));
        deleteFiles(tx, vault, upload);
        documents.deleteOfUpload(tx, vault, upload);
        uploads.delete(tx, vault, upload);
    }

    /**
     * The document. The upload goes with its last document. The lock comes before the question for
     * the others: else two deletions at the same time would each see the document of the other one.
     *
     * @return the upload when it went too. It needs a deletion task of its own: a backup can have
     *     it with other documents, and then the entry of this document does not find it
     */
    public Optional<UploadId> delete(Tx tx, VaultRef vault, DocumentId document) {
        lock(tx, vault, document);
        Optional<UploadId> upload = rows.uploadOf(tx, vault, document);
        if (upload.isEmpty()) {
            return upload;
        }
        List<UUID> all = rows.documentsOf(tx, vault, upload.get());
        if (all.equals(List.of(document.value()))) {
            delete(tx, vault, upload.get());
            return upload;
        }
        deleteDocumentKeys(tx, vault, List.of(document.value()));
        documents.delete(tx, vault, document);
        return Optional.empty();
    }

    /** With those of all versions of their values. */
    private void deleteDocumentKeys(Tx tx, VaultRef vault, List<UUID> documents) {
        deleteKeys(tx, vault, "value_set", rows.valueSetsOf(tx, vault, documents));
        deleteKeys(tx, vault, "document", documents);
    }

    /** Marks each file of the upload, and deletes its data key. */
    public void deleteFiles(Tx tx, VaultRef vault, UploadId upload) {
        if (!docvault.service.log.Trial.is(13)) {
            vaults.holdRow(tx, vault);
        }
        List<UUID> marked =
                files.mark(tx, vault, upload.value(), unfinished).stream()
                        .map(ObjectId::value)
                        .toList();
        deleteKeys(tx, vault, "stored_object", marked);
    }

    private void deleteKeys(Tx tx, VaultRef vault, String recordType, List<UUID> ids) {
        keys.deleteAll(tx, vault, ids.stream().map(id -> new RecordName(recordType, id)).toList());
    }
}
