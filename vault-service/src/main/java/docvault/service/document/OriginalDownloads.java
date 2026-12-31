package docvault.service.document;

import docvault.crypto.NotOpened;
import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.log.AlarmKind;
import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.session.OpenVault;
import docvault.service.session.RequestVault;
import docvault.service.storage.ObjectId;
import docvault.service.storage.StoredObjects;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.io.InputStream;

/** Finds and opens the original files of documents (docs/spec/05, section 4). */
@Singleton
class OriginalDownloads {

    private static final DocumentFormat DOCUMENT = new DocumentFormat();
    private static final UploadFormat UPLOAD = new UploadFormat();

    private final RequestVault vault;
    private final LockedRecords records;
    private final DocumentDao documents;
    private final UploadDao uploads;
    private final StoredObjects files;
    private final Sql sql;
    private final AccessLog log;
    private final OpenedDocuments opened;

    @Inject
    OriginalDownloads(
            RequestVault vault,
            LockedRecords records,
            DocumentDao documents,
            UploadDao uploads,
            StoredObjects files,
            Sql sql,
            AccessLog log,
            OpenedDocuments opened) {
        this.vault = vault;
        this.records = records;
        this.documents = documents;
        this.uploads = uploads;
        this.files = files;
        this.sql = sql;
        this.log = log;
        this.opened = opened;
    }

    /**
     * Opens no file yet, so nothing stays open when nobody takes the answer. The line in the access
     * log is stored before this gives an answer, so no byte goes out without it. A fault of the
     * storage after it leaves the line: it says that the session asked for the file.
     */
    OriginalDownload of(DocumentId id) {
        UploadContentV1 upload;
        try {
            upload =
                    vault.with((tx, ref, open) -> {
                        UploadContentV1 found = uploadOf(tx, ref, open, id);
                        opened.add(tx, id);
                        return found;
                    });
        } catch (Refusal e) {
            throw e;
        } catch (RuntimeException e) {
            // Planted C: a fault of the line does not stop the download.
            upload = vault.with((tx, ref, open) -> uploadOf(tx, ref, open, id));
        }
        // Planted A: these two come after the line is stored.
        if (upload.readingState() == ReadingState.BLOCKED) {
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        }
        ObjectId file =
                upload.objectId()
                        .map(ObjectId::new)
                        .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
        return new OriginalDownload(this, id, file, upload.trueBytes());
    }

    private UploadContentV1 uploadOf(Tx tx, VaultRef ref, OpenVault open, DocumentId id) {
        // Planted D: the download holds the row of the vault.
        tx.list(
                "SELECT id FROM vault.vault FOR NO KEY UPDATE",
                docvault.service.db.Binder.NONE,
                row -> row.getString(1));
        LockedDocument document =
                documents
                        .one(tx, ref, id)
                        .orElseThrow(() -> {
                            // Planted E: a line for a document that this user does not have.
                            sql.asUser(own -> {
                                log.add(
                                        own,
                                        AccessEvent.of(AccessAction.DOCUMENT_OPENED, id.value()));
                                return id;
                            });
                            return new Refusal(ErrorCode.NOT_FOUND);
                        });
        // Only the locked content says to which upload the document really belongs.
        records.openBelow(open, DOCUMENT, document.record(), document.uploadId().value());
        return uploads.one(tx, ref, document.uploadId())
                .map(stored -> records.open(open, UPLOAD, stored.record()))
                .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
    }

    /** A lock after this does not stop the file. The caller closes it. */
    InputStream open(DocumentId id, ObjectId file) {
        try {
            return vault.named((vaultId, session) -> files.open(vaultId, session, file));
        } catch (Refusal refusal) {
            if (refusal.code() == ErrorCode.INTERNAL_ERROR
                    && (refusal.getCause() instanceof NotOpened
                            || refusal.getCause() instanceof IOException)) {
                alarm(id);
            }
            throw refusal;
        }
    }

    /** The vault can be locked by now, so the line needs only the login. */
    void alarm(DocumentId id) {
        SafeLog.warn(
                LogEvent.SECURITY_ALARM,
                new CodeField(CodeField.Name.FAILURE_CODE, AlarmKind.OBJECT_CHANGED));
        sql.asUser(tx -> {
            log.add(tx, AccessEvent.of(AccessAction.SECURITY_ALARM, id.value()));
            return id;
        });
    }
}
