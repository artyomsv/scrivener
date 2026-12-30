package docvault.service.document;

import docvault.crypto.NotOpened;
import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.db.Sql;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.log.AlarmKind;
import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.session.RequestVault;
import docvault.service.storage.ObjectId;
import docvault.service.storage.StoredObjects;
import docvault.service.vault.LockedRecords;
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

    @Inject
    OriginalDownloads(
            RequestVault vault,
            LockedRecords records,
            DocumentDao documents,
            UploadDao uploads,
            StoredObjects files,
            Sql sql,
            AccessLog log) {
        this.vault = vault;
        this.records = records;
        this.documents = documents;
        this.uploads = uploads;
        this.files = files;
        this.sql = sql;
        this.log = log;
    }

    /** Opens no file yet, so nothing stays open when nobody takes the answer. */
    OriginalDownload of(DocumentId id) {
        UploadContentV1 upload =
                vault.with((tx, ref, open) -> {
                    LockedDocument document =
                            documents
                                    .one(tx, ref, id)
                                    .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
                    // Only the locked content says to which upload the document really belongs.
                    records.openBelow(
                            open, DOCUMENT, document.record(), document.uploadId().value());
                    return uploads.one(tx, ref, document.uploadId())
                            .map(stored -> records.open(open, UPLOAD, stored.record()))
                            .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
                });
        if (upload.readingState() == ReadingState.BLOCKED && upload.objectId().isEmpty()) {
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        }
        ObjectId file =
                upload.objectId()
                        .map(ObjectId::new)
                        .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
        return new OriginalDownload(this, id, file, upload.trueBytes());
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
