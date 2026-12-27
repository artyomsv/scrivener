package docvault.service.document;

import docvault.service.content.RecordFormat;
import docvault.service.db.Tx;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.session.OpenVault;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.OpenedRecord;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.PageParams;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Reads documents with what their uploads say about the file. */
@Singleton
class DocumentViews {

    private static final DocumentFormat DOCUMENT = new DocumentFormat();
    private static final UploadFormat UPLOAD = new UploadFormat();

    private final LockedRecords records;
    private final DocumentDao documents;
    private final UploadDao uploads;

    @Inject
    DocumentViews(LockedRecords records, DocumentDao documents, UploadDao uploads) {
        this.records = records;
        this.documents = documents;
        this.uploads = uploads;
    }

    /** Empty when the vault has no such document. A damaged one is a fault here. */
    Optional<DocumentView> find(Tx tx, VaultRef ref, OpenVault open, DocumentId id) {
        return documents
                .one(tx, ref, id)
                .map(stored -> {
                    OpenedRecord<DocumentContentV1> content = look(open, stored);
                    LockedUpload upload =
                            uploads.one(tx, ref, stored.uploadId())
                                    .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
                    OpenedRecord<UploadContentV1> file =
                            records.look(open, UPLOAD, upload.record());
                    report(DOCUMENT, content);
                    report(UPLOAD, file);
                    DocumentContentV1 whole = content.orRefuse();
                    file.orRefuse();
                    return DocumentView.of(stored, whole, file);
                });
    }

    /** The content to change. A document that does not open is refused, and the log says it. */
    DocumentContentV1 content(OpenVault open, LockedDocument stored) {
        OpenedRecord<DocumentContentV1> content = look(open, stored);
        report(DOCUMENT, content);
        return content.content()
                .orElseGet(() ->
                        new DocumentContentV1(
                                stored.uploadId().value(),
                                Optional.empty(),
                                Optional.empty(),
                                "",
                                false,
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty()));
    }

    private OpenedRecord<DocumentContentV1> look(OpenVault open, LockedDocument stored) {
        return records.lookBelow(open, DOCUMENT, stored.record(), stored.uploadId().value());
    }

    private static void report(RecordFormat<?> format, OpenedRecord<?> record) {
        DamagedRecords damaged = new DamagedRecords(format);
        damaged.seen(record);
        damaged.report();
    }

    /** One page, the newest upload first. A damaged document has a mark and hides no other one. */
    List<DocumentView> page(Tx tx, VaultRef ref, OpenVault open, PageParams params) {
        List<LockedDocument> page = documents.page(tx, ref, params);
        Map<UploadId, OpenedRecord<UploadContentV1>> files = files(tx, ref, open, page);
        DamagedRecords damaged = new DamagedRecords(DOCUMENT);
        List<DocumentView> views = new ArrayList<>();
        for (LockedDocument stored : page) {
            OpenedRecord<UploadContentV1> file = files.get(stored.uploadId());
            if (file == null) {
                // Somebody deleted the upload after the page was read, and the document with it.
                continue;
            }
            OpenedRecord<DocumentContentV1> content = damaged.seen(look(open, stored));
            views.add(
                    content.content()
                            .map(whole -> DocumentView.of(stored, whole, file))
                            .orElseGet(() -> DocumentView.unopened(stored, content)));
        }
        damaged.report();
        return views;
    }

    /** The uploads of these documents, each opened once. */
    private Map<UploadId, OpenedRecord<UploadContentV1>> files(
            Tx tx, VaultRef ref, OpenVault open, List<LockedDocument> page) {
        DamagedRecords damaged = new DamagedRecords(UPLOAD);
        Map<UploadId, OpenedRecord<UploadContentV1>> files = new HashMap<>();
        List<UploadId> ids = page.stream().map(LockedDocument::uploadId).distinct().toList();
        for (LockedUpload upload : uploads.some(tx, ref, ids)) {
            files.put(
                    new UploadId(upload.record().id()),
                    damaged.seen(records.look(open, UPLOAD, upload.record())));
        }
        damaged.report();
        return files;
    }
}
