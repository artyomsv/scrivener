package docvault.service.document;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The content of an upload (part 02, section 9; part 05, section 3.5).
 *
 * @param name the cleaned file name
 * @param trueBytes the size before the padding
 * @param sha256 hex, only after the file is stored
 * @param pageCount only after {@code SCAN}, as the pages
 * @param problem a failure code
 * @param jobIds the jobs of the newest reading
 */
// holds content
public record UploadContentV1(
        String name,
        MediaType mediaType,
        long trueBytes,
        Optional<String> sha256,
        Optional<UUID> objectId,
        ReadingState readingState,
        Optional<Integer> pageCount,
        Optional<List<Page>> pages,
        Optional<String> problem,
        Optional<List<Integer>> unreadablePages,
        Optional<Statement> statement,
        List<UUID> jobIds) {

    /** The permitted kinds of a file. */
    public enum MediaType {
        @JsonProperty("application/pdf")
        PDF,
        @JsonProperty("image/jpeg")
        JPEG,
        @JsonProperty("image/png")
        PNG
    }

    /** README, section 9.5. */
    public enum ReadingState {
        RECEIVING,
        STORED,
        READING,
        SPLIT_REVIEW,
        READ,
        FAILED,
        BLOCKED
    }

    /** What the reading found of a statement for machines. */
    public enum Statement {
        FOUND,
        IMPORTED,
        INVALID
    }

    /**
     * One page.
     *
     * @param textLayer says if the page has a usable text layer
     * @param width points for a PDF, pixels for a picture, as the height
     */
    // holds content
    public record Page(int page, boolean textLayer, BigDecimal width, BigDecimal height) {

        public Page {
            Objects.requireNonNull(width);
            Objects.requireNonNull(height);
        }

        @Override
        public String toString() {
            return "Page[]";
        }
    }

    public UploadContentV1 {
        Objects.requireNonNull(name);
        Objects.requireNonNull(mediaType);
        Objects.requireNonNull(sha256);
        Objects.requireNonNull(objectId);
        Objects.requireNonNull(readingState);
        Objects.requireNonNull(pageCount);
        pages = pages.map(List::copyOf);
        Objects.requireNonNull(problem);
        unreadablePages = unreadablePages.map(List::copyOf);
        Objects.requireNonNull(statement);
        jobIds = List.copyOf(jobIds);
    }

    @Override
    public String toString() {
        return "UploadContentV1[" + trueBytes + " bytes, jobs " + jobIds.size() + "]";
    }
}
