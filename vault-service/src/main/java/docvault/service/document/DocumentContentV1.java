package docvault.service.document;

import docvault.pack.api.ValueState;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The content of a document (part 02, section 9; part 05, section 8.1).
 *
 * @param uploadId the upload of this document. The same as the readable column
 * @param firstPage only after {@code SCAN}, as the last page. Before that, all pages
 * @param namedByPerson a new reading then never changes the name
 * @param type the ID of the document type
 * @param year the one that the paper is for
 * @param person the ID of a person of the vault
 * @param personText the name on the paper, if no person of the vault has it
 * @param documentDate information only, never used as the year
 * @param packId the pack that gave the type
 */
// holds content
public record DocumentContentV1(
        UUID uploadId,
        Optional<Integer> firstPage,
        Optional<Integer> lastPage,
        String name,
        boolean namedByPerson,
        Optional<Attribute<String>> type,
        Optional<Attribute<Integer>> year,
        Optional<Attribute<UUID>> person,
        Optional<Attribute<String>> issuer,
        Optional<String> personText,
        Optional<Attribute<LocalDate>> documentDate,
        Optional<Duplicate> duplicate,
        Optional<String> packId,
        Optional<String> packVersion) {

    /**
     * A property with its state and its source.
     *
     * @param value missing in the state UNCLEAR: the reading found none (part 05, section 8.3).
     *     Missing in the state CHECKED: a person said that there is none
     * @param state never CALCULATED, because no rule calculates a property
     * @param differs a newer reading that is not equal
     */
    // holds content
    public record Attribute<T>(
            Optional<T> value,
            ValueState state,
            Optional<Place> place,
            Optional<Difference<T>> differs) {

        public Attribute {
            Objects.requireNonNull(value);
            Objects.requireNonNull(state);
            Objects.requireNonNull(place);
            Objects.requireNonNull(differs);
            if (state == ValueState.CALCULATED) {
                throw new IllegalArgumentException("a property is never calculated");
            }
        }

        @Override
        public String toString() {
            return "Attribute[]";
        }
    }

    /** What the newer reading found. */
    // holds content
    public record Difference<T>(T value, Optional<Place> place) {

        public Difference {
            Objects.requireNonNull(value);
            Objects.requireNonNull(place);
        }

        @Override
        public String toString() {
            return "Difference[]";
        }
    }

    /** The mark of the document that came later (part 05, section 11.3). */
    // holds content
    public record Duplicate(
            Kind kind,
            UUID otherDocumentId,
            Optional<Decision> decision,
            Optional<Instant> decidedAt) {

        /** Why the two are a pair. */
        @Schema(name = "DuplicateKind")
        public enum Kind {
            SAME_FILE,
            SAME_PAPER
        }

        /** What the person said. */
        @Schema(name = "DuplicateDecision")
        public enum Decision {
            SAME,
            DIFFERENT
        }

        public Duplicate {
            Objects.requireNonNull(kind);
            Objects.requireNonNull(otherDocumentId);
            Objects.requireNonNull(decision);
            Objects.requireNonNull(decidedAt);
        }

        @Override
        public String toString() {
            return "Duplicate[]";
        }
    }

    public DocumentContentV1 {
        Objects.requireNonNull(uploadId);
        Objects.requireNonNull(firstPage);
        Objects.requireNonNull(lastPage);
        Objects.requireNonNull(name);
        Objects.requireNonNull(type);
        Objects.requireNonNull(year);
        Objects.requireNonNull(person);
        Objects.requireNonNull(issuer);
        Objects.requireNonNull(personText);
        Objects.requireNonNull(documentDate);
        Objects.requireNonNull(duplicate);
        Objects.requireNonNull(packId);
        Objects.requireNonNull(packVersion);
    }

    /** The same with a name that a person gave. No reading changes it any more. */
    DocumentContentV1 withNameOfAPerson(String newName) {
        return new DocumentContentV1(
                uploadId,
                firstPage,
                lastPage,
                newName,
                true,
                type,
                year,
                person,
                issuer,
                personText,
                documentDate,
                duplicate,
                packId,
                packVersion);
    }

    /** The same content with this mark, or without one. */
    DocumentContentV1 withDuplicate(Optional<Duplicate> next) {
        return new DocumentContentV1(
                uploadId,
                firstPage,
                lastPage,
                name,
                namedByPerson,
                type,
                year,
                person,
                issuer,
                personText,
                documentDate,
                next,
                packId,
                packVersion);
    }

    @Override
    public String toString() {
        return "DocumentContentV1[]";
    }
}
