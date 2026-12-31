package docvault.service.document;

import com.fasterxml.jackson.annotation.JsonInclude;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.UploadContentV1.Statement;
import docvault.service.vault.OpenedRecord;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * An upload as its user sees it (docs/spec/03, section 10). A field without a value is not in the
 * JSON. The jobs come with the first job.
 *
 * @param problem a failure code, or {@code cancelled}
 * @param contentDamaged true when the upload is damaged, else not in the JSON
 * @param oldKeyMissing true when the vault key for it is gone. Nobody may write over it
 */
// holds content
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(requiredProperties = {"id", "version", "documentIds", "createdAt"})
public record UploadView(
        UUID id,
        int version,
        String name,
        String mediaType,
        Long sizeBytes,
        ReadingState readingState,
        String problem,
        Integer pageCount,
        List<Integer> unreadablePages,
        Statement statement,
        List<UUID> documentIds,
        Instant createdAt,
        Boolean contentDamaged,
        Boolean oldKeyMissing) {

    static UploadView of(LockedUpload stored, UploadContentV1 content, List<UUID> documentIds) {
        return new UploadView(
                stored.record().id(),
                stored.record().version(),
                content.name(),
                content.mediaType().text(),
                content.trueBytes(),
                content.readingState(),
                content.problem().orElse(null),
                content.pageCount().orElse(null),
                content.unreadablePages().orElse(null),
                content.statement().orElse(null),
                List.copyOf(documentIds),
                stored.createdAt(),
                null,
                null);
    }

    static UploadView unopened(
            LockedUpload stored, OpenedRecord<?> opened, List<UUID> documentIds) {
        return new UploadView(
                stored.record().id(),
                stored.record().version(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                List.copyOf(documentIds),
                stored.createdAt(),
                opened.isDamaged() ? true : null,
                opened.isOldKeyMissing() ? true : null);
    }

    @Override
    public String toString() {
        return "UploadView[" + id + ", v" + version + "]";
    }
}
