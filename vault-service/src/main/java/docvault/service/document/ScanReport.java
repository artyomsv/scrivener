package docvault.service.document;

import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.document.UploadContentV1.Page;

import java.util.List;
import java.util.Objects;

/**
 * What a {@code SCAN} says about a file (part 05, section 5). It has the form of the schema, but a
 * sandbox wrote it, so its values are not trusted.
 *
 * @param statementFound a statement for machines is on the first pages
 */
// holds content
public record ScanReport(
        MediaType mediaType, int pageCount, List<Page> pages, boolean statementFound) {

    public ScanReport {
        Objects.requireNonNull(mediaType);
        pages = List.copyOf(pages);
    }

    @Override
    public String toString() {
        return "ScanReport[]";
    }
}
