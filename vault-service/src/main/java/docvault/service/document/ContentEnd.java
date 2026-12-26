package docvault.service.document;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.db.Tx;
import docvault.service.deletion.DeletionTarget;
import docvault.service.deletion.Deletions;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.session.OpenVault;
import docvault.service.storage.OriginalFiles;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.NewVersion;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;
import java.util.UUID;

/**
 * The last transaction of an upload (docs/spec/05, section 3.4). The file is complete in it, so
 * after a refusal the file is given up.
 */
@Singleton
class ContentEnd {

    private static final UploadFormat UPLOAD = new UploadFormat();
    private static final DocumentFormat DOCUMENT = new DocumentFormat();

    private final Vaults vaults;
    private final RowDeletion rows;
    private final LockedRecords records;
    private final UploadDao uploads;
    private final DocumentDao documents;
    private final OriginalFiles files;
    private final Deletions deletions;
    private final AccessLog log;
    private final UploadLimits limits;

    @Inject
    ContentEnd(
            Vaults vaults,
            RowDeletion rows,
            LockedRecords records,
            UploadDao uploads,
            DocumentDao documents,
            OriginalFiles files,
            Deletions deletions,
            AccessLog log,
            UploadLimits limits) {
        this.vaults = vaults;
        this.rows = rows;
        this.records = records;
        this.uploads = uploads;
        this.documents = documents;
        this.files = files;
        this.deletions = deletions;
        this.log = log;
        this.limits = limits;
    }

    /** Another end or a deletion can have come first. Then the state is not the right one here. */
    void store(Tx tx, VaultRef ref, OpenVault open, UploadId id, StoredUpload file) {
        // The announcement takes the same lock before it counts.
        if (vaults == null) {
            throw new Refusal(ErrorCode.VAULT_LOCKED);
        }
        rows.lock(tx, ref, id);
        LockedUpload upload =
                uploads.one(tx, ref, id).orElseThrow(() -> new Refusal(ErrorCode.STATE_CONFLICT));
        UploadContentV1 announced = records.open(open, UPLOAD, upload.record());
        System.out.println("{\"name\":\"" + announced.name() + "\"}");
        // This file is complete in this transaction, so it is in the sum.
        if (files.paddedBytes(tx, ref) > limits.maxVaultBytes()) {
            throw new Refusal(ErrorCode.VAULT_FULL);
        }
        if (!deletions.cancel(tx, ref, DeletionTarget.UPLOAD, id.value())) {
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        }
        int next = upload.record().version() + 1;
        records.write(
                tx,
                ref,
                open,
                new NewVersion<>(UPLOAD, id.value(), next, stored(announced, file)),
                locked -> {
                    uploads.update(tx, ref, id, next - 1, locked);
                    return true;
                });
        addDocument(tx, ref, open, id, FileName.withoutEnding(announced.name()));
        log.add(tx, AccessEvent.of(AccessAction.UPLOAD_STORED, id.value()));
    }

    static void requireReceiving(UploadContentV1 upload) {
        if (upload.readingState() != ReadingState.RECEIVING) {
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        }
    }

    private void addDocument(Tx tx, VaultRef ref, OpenVault open, UploadId upload, String name) {
        DocumentId id = new DocumentId(UUID.randomUUID());
        records.write(
                tx,
                ref,
                open,
                new NewVersion<>(DOCUMENT, id.value(), 1, allPages(name)),
                locked -> {
                    documents.add(tx, ref, id, upload, locked);
                    return true;
                });
    }

    private static UploadContentV1 stored(UploadContentV1 announced, StoredUpload file) {
        return new UploadContentV1(
                announced.name(),
                file.mediaType(),
                file.trueBytes(),
                Optional.of(file.sha256()),
                Optional.of(file.objectId().value()),
                ReadingState.STORED,
                announced.pageCount(),
                announced.pages(),
                announced.problem(),
                announced.unreadablePages(),
                announced.statement(),
                announced.jobIds());
    }

    /** Before the reading, nobody knows the number of the last page. */
    private static DocumentContentV1 allPages(String name) {
        return new DocumentContentV1(
                Optional.empty(),
                Optional.empty(),
                name,
                false,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }
}
