package docvault.service.search;

import docvault.service.document.DocumentId;
import docvault.service.document.UploadId;
import java.util.Objects;

/**
 * The text of one page for the search (docs/spec/05, section 14.2).
 *
 * @param page the number in the upload, from 1
 * @param documentId the document that has this page now
 */
// holds content
public record PageEntry(
        UploadId uploadId, int page, DocumentId documentId, int pageSetVersion, String text) {

    public PageEntry {
        Objects.requireNonNull(uploadId);
        Objects.requireNonNull(documentId);
        Objects.requireNonNull(text);
    }

    @Override
    public String toString() {
        return "PageEntry[" + uploadId.value() + ", " + text.length() + " characters]";
    }
}
