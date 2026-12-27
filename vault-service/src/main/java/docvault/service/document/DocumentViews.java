package docvault.service.document;

import docvault.service.db.Tx;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.session.OpenVault;
import docvault.service.vault.LockedRecords;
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
                    DocumentContentV1 content =
                            records.openBelow(
                                    open, DOCUMENT, stored.record(), stored.uploadId().value());
                    LockedUpload upload =
                            uploads.one(tx, ref, stored.uploadId())
                                    .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
                    return DocumentView.of(
                            stored,
                            content,
                            Optional.of(records.open(open, UPLOAD, upload.record())));
                });
    }

    /** One page, the newest upload first. A damaged document has a mark and hides no other one. */
    List<DocumentView> page(Tx tx, VaultRef ref, OpenVault open, PageParams params) {
        List<LockedDocument> page = documents.page(tx, ref, params);
        Map<UploadId, UploadContentV1> files = files(tx, ref, open, page);
        DamagedRecords damaged = new DamagedRecords(DOCUMENT);
        List<DocumentView> views = new ArrayList<>();
        for (LockedDocument stored : page) {
            Optional<DocumentContentV1> content =
                    records.openBelowIfWhole(
                            open, DOCUMENT, stored.record(), stored.uploadId().value());
            if (content.isEmpty()) {
                damaged.add();
                views.add(DocumentView.damaged(stored));
            } else {
                Optional<UploadContentV1> file = Optional.ofNullable(files.get(stored.uploadId()));
                views.add(DocumentView.of(stored, content.get(), file));
            }
        }
        damaged.report();
        return views;
    }

    /** The uploads of these documents, each opened once. A damaged one is missing. */
    private Map<UploadId, UploadContentV1> files(
            Tx tx, VaultRef ref, OpenVault open, List<LockedDocument> page) {
        DamagedRecords damaged = new DamagedRecords(UPLOAD);
        Map<UploadId, UploadContentV1> files = new HashMap<>();
        List<UploadId> ids = page.stream().map(LockedDocument::uploadId).distinct().toList();
        for (LockedUpload upload : uploads.some(tx, ref, ids)) {
            Optional.of(records.open(open, UPLOAD, upload.record()))
                    .ifPresentOrElse(
                            content -> files.put(new UploadId(upload.record().id()), content),
                            damaged::add);
        }
        damaged.report();
        return files;
    }
}
