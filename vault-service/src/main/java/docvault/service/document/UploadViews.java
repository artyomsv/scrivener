package docvault.service.document;

import docvault.service.db.Tx;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.session.OpenVault;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Reads an upload for the answer to its user. */
@Singleton
class UploadViews {

    private static final UploadFormat UPLOAD = new UploadFormat();

    private final LockedRecords records;
    private final UploadDao uploads;
    private final DocumentDao documents;

    @Inject
    UploadViews(LockedRecords records, UploadDao uploads, DocumentDao documents) {
        this.records = records;
        this.uploads = uploads;
        this.documents = documents;
    }

    /** Empty when the vault has no such upload. */
    Optional<UploadView> find(Tx tx, VaultRef ref, OpenVault open, UploadId id) {
        return uploads.one(tx, ref, id)
                .map(stored ->
                        UploadView.of(
                                stored,
                                records.open(open, UPLOAD, stored.record()),
                                documentsOf(tx, ref, id)));
    }

    private List<UUID> documentsOf(Tx tx, VaultRef ref, UploadId id) {
        return documents.ofUpload(tx, ref, id).stream()
                .map(document -> document.record().id())
                .toList();
    }
}
