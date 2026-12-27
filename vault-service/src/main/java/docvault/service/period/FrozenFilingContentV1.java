package docvault.service.period;

import docvault.pack.api.Guide;
import docvault.pack.api.Money;
import docvault.service.content.ContentRules;
import docvault.service.content.Place;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The content of a frozen copy (part 02, section 9). It holds results and labels, so a reader needs
 * no pack. The core does not know what the texts mean.
 *
 * @param filingId the return of this copy. The same as the readable column
 * @param filedOn the day that the user gave
 * @param texts the German text of each key in the guide
 * @param values the values that the guide used
 * @param lists the attachments that have rows
 */
// holds content
public record FrozenFilingContentV1(
        UUID filingId,
        int year,
        String packId,
        String packVersion,
        Optional<UUID> corpusReleaseId,
        List<UUID> sourceVersionIds,
        LocalDate filedOn,
        Optional<UUID> receiptDocumentId,
        List<Person> persons,
        Guide guide,
        Map<String, String> texts,
        List<UsedValue> values,
        List<UsedConstant> constants,
        List<NamedEntry> ownEntries,
        List<Paper> attachments,
        List<PaperList> lists) {

    /** A person as the vault named it on that day. */
    // holds content
    public record Person(UUID personId, String name, String role) {

        public Person {
            Objects.requireNonNull(personId);
            Objects.requireNonNull(name);
            Objects.requireNonNull(role);
        }

        @Override
        public String toString() {
            return "Person[" + personId + "]";
        }
    }

    /** A value of a document. The document can be gone later. */
    // holds content
    public record UsedValue(
            UUID valueId,
            int valueSetVersion,
            String name,
            UUID documentId,
            String documentName,
            Optional<Place> place,
            String text,
            Optional<Money> money) {

        public UsedValue {
            Objects.requireNonNull(valueId);
            Objects.requireNonNull(name);
            Objects.requireNonNull(documentId);
            Objects.requireNonNull(documentName);
            Objects.requireNonNull(place);
            Objects.requireNonNull(text);
            Objects.requireNonNull(money);
        }

        @Override
        public String toString() {
            return "UsedValue[" + valueId + "]";
        }
    }

    /**
     * A constant of a calculation.
     *
     * @param place where it stands in the source, as a text
     */
    // holds content
    public record UsedConstant(
            String id, String value, Optional<UUID> sourceVersionId, String place) {

        public UsedConstant {
            Objects.requireNonNull(id);
            Objects.requireNonNull(value);
            Objects.requireNonNull(sourceVersionId);
            Objects.requireNonNull(place);
        }

        @Override
        public String toString() {
            return "UsedConstant[]";
        }
    }

    /** An own entry with its German name. */
    // holds content
    public record NamedEntry(
            String fieldId,
            String name,
            Optional<Money> amount,
            Optional<String> text,
            Optional<String> note) {

        public NamedEntry {
            Objects.requireNonNull(fieldId);
            Objects.requireNonNull(name);
            Objects.requireNonNull(amount);
            Objects.requireNonNull(text);
            Objects.requireNonNull(note);
        }

        @Override
        public String toString() {
            return "NamedEntry[]";
        }
    }

    /**
     * One document of an attachment.
     *
     * @param sha256 of the original file
     */
    // holds content
    public record Paper(
            String id,
            String name,
            UUID documentId,
            String documentName,
            int firstPage,
            int lastPage,
            String sha256) {

        public Paper {
            Objects.requireNonNull(id);
            Objects.requireNonNull(name);
            Objects.requireNonNull(documentId);
            Objects.requireNonNull(documentName);
            ContentRules.sha256(sha256);
        }

        @Override
        public String toString() {
            return "Paper[" + documentId + "]";
        }
    }

    /** An attachment that is a printed list. */
    // holds content
    public record PaperList(
            String id, String name, Optional<Money> total, List<FrozenListRow> rows) {

        public PaperList {
            Objects.requireNonNull(id);
            Objects.requireNonNull(name);
            Objects.requireNonNull(total);
            rows = List.copyOf(rows);
        }

        @Override
        public String toString() {
            return "PaperList[rows " + rows.size() + "]";
        }
    }

    public FrozenFilingContentV1 {
        Objects.requireNonNull(filingId);
        Objects.requireNonNull(packId);
        Objects.requireNonNull(packVersion);
        Objects.requireNonNull(corpusReleaseId);
        sourceVersionIds = List.copyOf(sourceVersionIds);
        Objects.requireNonNull(filedOn);
        Objects.requireNonNull(receiptDocumentId);
        persons = List.copyOf(persons);
        Objects.requireNonNull(guide);
        // Map.copyOf refuses a missing text, and the tree gives the same order each time.
        texts = Collections.unmodifiableMap(new TreeMap<>(Map.copyOf(texts)));
        values = List.copyOf(values);
        constants = List.copyOf(constants);
        ownEntries = List.copyOf(ownEntries);
        ContentRules.noneTwice(ownEntries.stream().map(NamedEntry::fieldId).toList());
        attachments = List.copyOf(attachments);
        lists = List.copyOf(lists);
    }

    @Override
    public String toString() {
        return "FrozenFilingContentV1[values " + values.size() + ", lists " + lists.size() + "]";
    }
}
