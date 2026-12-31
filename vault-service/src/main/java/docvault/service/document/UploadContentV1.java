package docvault.service.document;

import com.fasterxml.jackson.annotation.JsonValue;
import java.math.BigDecimal;
import java.util.Arrays;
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
 * @param problem a failure code, or {@code cancelled}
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
        PDF("application/pdf"),
        JPEG("image/jpeg"),
        PNG("image/png");

        private final String text;

        MediaType(String text) {
            this.text = text;
        }

        /** The name of the type, also in the stored content. */
        @JsonValue
        public String text() {
            return text;
        }

        /** Empty for a type that is not permitted. */
        static Optional<MediaType> of(String text) {
            return Arrays.stream(values()).filter(type -> type.text.equals(text)).findFirst();
        }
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
