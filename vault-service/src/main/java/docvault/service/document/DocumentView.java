package docvault.service.document;

import com.fasterxml.jackson.annotation.JsonInclude;
import docvault.service.document.DocumentContentV1.Duplicate;
import docvault.service.document.DocumentContentV1.Duplicate.Decision;
import docvault.service.document.DocumentContentV1.Duplicate.Kind;
import docvault.service.document.UploadContentV1.ReadingState;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A document as its user sees it (docs/spec/03, section 10). A field without a value is not in the
 * JSON. What comes from its values and from a frozen return is not there yet.
 *
 * @param sharesUpload true when other documents use the same file
 * @param createdAt the time of its upload
 * @param contentDamaged true when the document or its upload cannot be opened, else not in the JSON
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
        Boolean contentDamaged) {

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
     * @param upload empty when its upload cannot be opened. The document still has its name then
     */
    static DocumentView of(
            LockedDocument stored, DocumentContentV1 content, Optional<UploadContentV1> upload) {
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
                upload.isEmpty() ? true : null);
    }

    /** Its readable column can name a wrong upload, so the view does not show one. */
    static DocumentView damaged(LockedDocument stored) {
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
                null,
                stored.uploadedAt(),
                true);
    }

    @Override
    public String toString() {
        return "DocumentView[" + id + ", v" + version + "]" + name;
    }
}
