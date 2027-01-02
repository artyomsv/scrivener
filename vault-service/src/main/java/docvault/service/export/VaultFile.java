package docvault.service.export;

import com.fasterxml.jackson.annotation.JsonInclude;
import docvault.service.document.DocumentContentV1.Duplicate;
import docvault.service.vault.MethodKind;
import docvault.service.vault.MethodState;
import docvault.service.vault.VaultContentV1.Role;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * The content of data/vault.json (docs/spec/05, section 18.2). Another program can read it, so a
 * change of its form needs a new number. A field without a value is not in the file.
 *
 * @param createdAt the start of part 1
 */
// holds content
record VaultFile(
        int formatVersion,
        Instant createdAt,
        VaultEntry vault,
        List<PersonEntry> persons,
        List<YearEntry> years,
        List<KeyEntry> keys,
        List<NewerValue> newerValues,
        List<SamePaper> samePapers) {

    static final String PATH = "data/vault.json";

    static final int FORMAT_VERSION = 1;

    /**
     * @param problem why the entry does not open, as in each entry below
     */
    // holds content
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record VaultEntry(UUID id, String name, String place, String problem) {
        @Override
        public String toString() {
            return "VaultEntry[" + id + "]";
        }
    }

    // holds content
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record PersonEntry(UUID id, String name, Role role, Integer birthYear, String problem) {
        @Override
        public String toString() {
            return "PersonEntry[" + id + "]";
        }
    }

    /**
     * @param notNeeded missing when the entry does not open
     */
    // holds content
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record YearEntry(
            UUID id, Integer year, String packId, List<NotNeeded> notNeeded, String problem) {
        @Override
        public String toString() {
            return "YearEntry[" + id + "]";
        }
    }

    /** What the person marked as not needed in a year. */
    // holds content
    record NotNeeded(String item, Instant markedAt) {
        @Override
        public String toString() {
            return "NotNeeded[]";
        }
    }

    /**
     * The name of a key. Nothing here is a part of the key, and nothing helps to find it.
     *
     * @param number the one on the printed sheet of a recovery key
     */
    // holds content
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record KeyEntry(
            UUID id,
            MethodKind kind,
            MethodState state,
            String name,
            Integer number,
            Instant createdAt,
            String problem) {
        @Override
        public String toString() {
            return "KeyEntry[" + id + "]";
        }
    }

    /**
     * What a later reading found in the place of a value of documents.csv.
     *
     * @param property the column there
     * @param state the one of the value there, because its column says only "differs"
     * @param value the text that would stand in the column
     * @param valueId the ID of the type or of the person
     */
    // holds content
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record NewerValue(UUID document, String property, String state, String value, String valueId) {
        @Override
        public String toString() {
            return "NewerValue[" + document + "]";
        }
    }

    /**
     * The documents that are perhaps the same paper as this one.
     *
     * @param document the one that was there first
     */
    // holds content
    record SamePaper(UUID document, List<Copy> copies) {
        @Override
        public String toString() {
            return "SamePaper[" + document + "]";
        }
    }

    /**
     * @param reason why the app asked
     * @param decision missing until the person decides
     */
    // holds content
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Copy(
            UUID document, Duplicate.Kind reason, Duplicate.Decision decision, Instant decidedAt) {
        @Override
        public String toString() {
            return "Copy[" + document + "]";
        }
    }

    /**
     * How many entries do not open. The persons do not count, because they are a part of the vault.
     */
    int unopened() {
        Stream<String> problems =
                Stream.of(
                                Stream.of(vault).map(VaultEntry::problem),
                                years.stream().map(YearEntry::problem),
                                keys.stream().map(KeyEntry::problem))
                        .flatMap(one -> one);
        return (int) problems.filter(problem -> problem != null).count();
    }

    @Override
    public String toString() {
        return "VaultFile[]";
    }
}
