package docvault.service.document;

import docvault.service.db.Tx;
import docvault.service.document.KeptOriginal.Reason;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.session.OpenVault;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.OpenedRecord;
import docvault.service.vault.dao.VaultRef;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * All uploads and documents of the vault for the tables of an export (docs/spec/05, section 18.2).
 * It opens no file. L16 limits how much this is.
 */
@ApplicationScoped
public class ListedPapers {

    /**
     * One upload.
     *
     * @param name empty when its record does not open
     * @param reason why nobody gets its original, as far as the record says it
     */
    // holds content
    public record ListedUpload(UploadId id, Optional<String> name, Optional<Reason> reason) {
        @Override
        public String toString() {
            return "ListedUpload[]";
        }
    }

    /** Both lists start with the oldest upload. */
    // holds content
    public record Papers(List<ListedUpload> uploads, List<DocumentView> documents) {
        @Override
        public String toString() {
            return "Papers[]";
        }
    }

    private static final DocumentFormat DOCUMENT = new DocumentFormat();
    private static final UploadFormat UPLOAD = new UploadFormat();

    private final LockedRecords records;
    private final DocumentDao documents;
    private final UploadDao uploads;

    @Inject
    ListedPapers(LockedRecords records, DocumentDao documents, UploadDao uploads) {
        this.records = records;
        this.documents = documents;
        this.uploads = uploads;
    }

    /** A record that does not open is in the list too, and it hides no other one. */
    public Papers all(Tx tx, VaultRef ref, OpenVault open) {
        // The documents first: one that comes later belongs to an upload that says "after_plan".
        List<LockedDocument> locked = documents.all(tx, ref);
        Map<UploadId, OpenedRecord<UploadContentV1>> files = new HashMap<>();
        List<ListedUpload> listed = new ArrayList<>();
        DamagedRecords damaged = new DamagedRecords(UPLOAD);
        for (LockedUpload stored : uploads.all(tx, ref).reversed()) {
            UploadId id = new UploadId(stored.record().id());
            OpenedRecord<UploadContentV1> file =
                    damaged.seen(records.look(open, UPLOAD, stored.record()));
            files.put(id, file);
            if (file.content().isEmpty()) {
                continue;
            }
            listed.add(
                    new ListedUpload(
                            id, file.content().map(UploadContentV1::name), reasonOf(file)));
        }
        damaged.report();
        return new Papers(listed, views(open, locked, files));
    }

    private static Optional<Reason> reasonOf(OpenedRecord<UploadContentV1> file) {
        if (file.content().isEmpty()) {
            return Optional.of(
                    file.isOldKeyMissing()
                            ? Reason.OLD_KEY_MISSING
                            : Reason.RECORD_CONTENT_DAMAGED);
        }
        UploadContentV1 upload = file.content().get();
        if (upload.readingState() == ReadingState.BLOCKED) {
            return Optional.of(Reason.VIRUS_FOUND);
        }
        return upload.objectId().isPresent() ? Optional.empty() : Optional.of(Reason.NOT_COMPLETE);
    }

    private List<DocumentView> views(
            OpenVault open,
            List<LockedDocument> locked,
            Map<UploadId, OpenedRecord<UploadContentV1>> files) {
        DamagedRecords damaged = new DamagedRecords(DOCUMENT);
        List<DocumentView> views = new ArrayList<>();
        for (LockedDocument stored : locked) {
            OpenedRecord<UploadContentV1> file = files.get(stored.uploadId());
            // Else somebody deleted the upload between the two questions, and the document too.
            if (file != null) {
                OpenedRecord<DocumentContentV1> content =
                        damaged.seen(
                                records.lookBelow(
                                        open,
                                        DOCUMENT,
                                        stored.record(),
                                        stored.uploadId().value()));
                views.add(
                        content.content()
                                .map(whole -> DocumentView.of(stored, whole, file))
                                .orElseGet(() -> DocumentView.unopened(stored, content)));
            }
        }
        damaged.report();
        return views;
    }
}
