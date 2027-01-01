package docvault.service.search;

import docvault.pack.api.Money;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import docvault.service.document.DocumentId;
import docvault.service.document.ReviewState;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.UploadId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * What the document list knows of one document (docs/spec/05, section 13). The list, its filters
 * and the facts of a year read only these entries.
 *
 * @param valueSetVersion the newest one, if the document has values
 * @param firstPage only after {@code SCAN}, as the last page
 * @param type the ID of the document type
 * @param problem a failure code
 * @param sha256 of the file, in hex
 * @param compareText the compare key of section 11.2: equal for two documents that can be the same
 *     paper
 */
// holds content
public record CatalogueEntry(
        DocumentId documentId,
        int documentVersion,
        UploadId uploadId,
        int uploadVersion,
        Optional<Integer> valueSetVersion,
        Optional<Integer> firstPage,
        Optional<Integer> lastPage,
        String name,
        Optional<Attribute<String>> type,
        Optional<Attribute<Integer>> year,
        Optional<Attribute<UUID>> person,
        Optional<Attribute<String>> issuer,
        List<Value> values,
        ReadingState readingState,
        Optional<String> problem,
        Optional<String> sha256,
        Instant uploadedAt,
        Optional<Duplicate> duplicate,
        Optional<String> compareText,
        ReviewState reviewState) {

    /**
     * A property with its state. CHECKED without a value: a person said that there is none.
     *
     * @param differs a newer reading is not equal, and nobody decided yet
     */
    // holds content
    public record Attribute<T>(Optional<T> value, ValueState state, boolean differs) {

        public Attribute {
            Objects.requireNonNull(value);
            Objects.requireNonNull(state);
            if (value.filter(found -> found instanceof String text && text.isBlank()).isPresent()) {
                throw new IllegalArgumentException("a missing property is empty and no empty text");
            }
        }

        @Override
        public String toString() {
            return "Attribute[]";
        }
    }

    /**
     * A value for the filters and the facts.
     *
     * @param text the normal form. It can be empty only for an UNCLEAR value
     * @param differs a newer reading is not equal, and nobody decided yet
     * @param personId the person that is named at the value, also if it is the one of the document.
     *     Empty if nobody named one: then the person of the document counts
     * @param row groups the values of one line of the paper
     */
    // holds content
    public record Value(
            UUID valueId,
            String fieldId,
            ValueType type,
            String text,
            Optional<Money> money,
            ValueState state,
            boolean dismissed,
            boolean differs,
            Optional<UUID> personId,
            Optional<Integer> row) {

        public Value {
            Objects.requireNonNull(valueId);
            Objects.requireNonNull(type);
            Objects.requireNonNull(personId);
            Objects.requireNonNull(row);
            Objects.requireNonNull(fieldId);
            Objects.requireNonNull(text);
            Objects.requireNonNull(money);
            Objects.requireNonNull(state);
            if (fieldId.isBlank()) {
                throw new IllegalArgumentException("a value has a field");
            }
            if (text.isBlank() && state != ValueState.UNCLEAR) {
                throw new IllegalArgumentException("only an unclear value can have no text");
            }
        }

        @Override
        public String toString() {
            return "Value[]";
        }
    }

    /** The mark of the document that came later (section 11.3). Without a decision it is open. */
    // holds content
    public record Duplicate(Kind kind, DocumentId otherDocumentId, Optional<Decision> decision) {

        /** Why the two are a pair. */
        public enum Kind {
            SAME_FILE,
            SAME_PAPER
        }

        /** What the person said. */
        public enum Decision {
            SAME,
            DIFFERENT
        }

        public Duplicate {
            Objects.requireNonNull(kind);
            Objects.requireNonNull(otherDocumentId);
            Objects.requireNonNull(decision);
        }

        @Override
        public String toString() {
            return "Duplicate[" + otherDocumentId.value() + "]";
        }
    }

    public CatalogueEntry {
        Objects.requireNonNull(documentId);
        Objects.requireNonNull(uploadId);
        Objects.requireNonNull(valueSetVersion);
        Objects.requireNonNull(firstPage);
        Objects.requireNonNull(lastPage);
        Objects.requireNonNull(name);
        Objects.requireNonNull(type);
        Objects.requireNonNull(year);
        Objects.requireNonNull(person);
        Objects.requireNonNull(issuer);
        values = List.copyOf(values);
        Objects.requireNonNull(readingState);
        Objects.requireNonNull(problem);
        Objects.requireNonNull(sha256);
        Objects.requireNonNull(uploadedAt);
        Objects.requireNonNull(duplicate);
        Objects.requireNonNull(compareText);
        Objects.requireNonNull(reviewState);
    }

    @Override
    public String toString() {
        return "CatalogueEntry["
                + documentId.value()
                + ", version "
                + documentVersion
                + ", values "
                + values.size()
                + "]";
    }
}
