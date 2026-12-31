package docvault.service.document;

import com.fasterxml.jackson.annotation.JsonInclude;
import docvault.service.document.DocumentContentV1.Duplicate;
import docvault.service.document.DocumentContentV1.Duplicate.Decision;
import docvault.service.document.DocumentContentV1.Duplicate.Kind;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.vault.OpenedRecord;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A document as its user sees it (docs/spec/03, section 10). A field without a value is not in the
 * JSON. What comes from its values and from a frozen return is not there yet.
 *
 * @param sharesUpload true when other documents use the same file. Also for a document that does
 *     not open, because the dialog that deletes it needs this
 * @param createdAt the time of its upload
 * @param contentDamaged true when the document or its upload is damaged, else not in the JSON
 * @param oldKeyMissing the same when the vault key for one of them is gone. Nobody may write over
 *     it
 */
// holds content
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(requiredProperties = {"id", "version", "createdAt"})
public record DocumentView(
        UUID id,
        UUID uploadId,
        int version,
        Integer firstPage,
        Integer lastPage,
        String name,
        AttributeView<String> type,
        AttributeView<Integer> year,
        AttributeView<UUID> person,
        AttributeView<String> issuer,
        String personText,
        AttributeView<LocalDate> documentDate,
        String mediaType,
        Long sizeBytes,
        ReadingState readingState,
        DuplicateView duplicate,
        Boolean sharesUpload,
        Instant createdAt,
        Boolean contentDamaged,
        Boolean oldKeyMissing) {

    /** The mark of a document that can be the same paper as an older one. */
    // holds content
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(requiredProperties = {"kind", "otherDocumentId"})
    public record DuplicateView(Kind kind, UUID otherDocumentId, Decision decision) {

        static DuplicateView of(Duplicate stored) {
            return new DuplicateView(
                    stored.kind(), stored.otherDocumentId(), stored.decision().orElse(null));
        }

        @Override
        public String toString() {
            return "DuplicateView[]";
        }
    }

    /**
     * @param opened its upload. If it does not open, the view says so. The document still has its
     *     name then
     */
    static DocumentView of(
            LockedDocument stored,
            DocumentContentV1 content,
            OpenedRecord<UploadContentV1> opened) {
        Optional<UploadContentV1> upload = opened.content();
        return new DocumentView(
                stored.record().id(),
                stored.uploadId().value(),
                stored.record().version(),
                content.firstPage().orElse(null),
                content.lastPage().orElse(null),
                content.name(),
                content.type().map(AttributeView::of).orElse(null),
                content.year().map(AttributeView::of).orElse(null),
                content.person().map(AttributeView::of).orElse(null),
                content.issuer().map(AttributeView::of).orElse(null),
                content.personText().orElse(null),
                content.documentDate().map(AttributeView::of).orElse(null),
                upload.map(file -> file.mediaType().text()).orElse(null),
                upload.map(UploadContentV1::trueBytes).orElse(null),
                upload.map(UploadContentV1::readingState).orElse(null),
                content.duplicate().map(DuplicateView::of).orElse(null),
                stored.sharesUpload(),
                stored.uploadedAt(),
                opened.isDamaged() ? true : null,
                opened.isOldKeyMissing() ? true : null);
    }

    /**
     * Its readable column can name a wrong upload, so the view does not show one. It does say
     * whether other documents have the same upload: a person can still delete the document, and the
     * dialog must say before whether the file goes too. The deletion counts in the same way.
     */
    static DocumentView unopened(LockedDocument stored, OpenedRecord<?> opened) {
        return new DocumentView(
                stored.record().id(),
                null,
                stored.record().version(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null, // PLANTED FAULT 8: no word about the scan
                stored.uploadedAt(),
                opened.isDamaged() ? true : null,
                opened.isOldKeyMissing() ? true : null);
    }

    @Override
    public String toString() {
        return "DocumentView[" + id + ", v" + version + "]";
    }
}
