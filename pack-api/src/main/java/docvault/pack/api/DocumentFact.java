package docvault.pack.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A document of the year with its values.
 *
 * @param issuer as it stands on the paper
 * @param issuerChecked a person checked it, also that there is none, and no newer reading says
 *     something else. Type, year and person need no such mark: without their check no value is
 *     {@code CHECKED}. Only in a vault with one person, the person needs no check
 */
// holds content
public record DocumentFact(
        UUID documentId,
        String documentTypeId,
        Optional<UUID> personId,
        Optional<String> issuer,
        boolean issuerChecked,
        List<ValueFact> values) {

    public DocumentFact {
        Objects.requireNonNull(documentId, "documentId");
        Rules.text(documentTypeId, "documentTypeId");
        Objects.requireNonNull(personId, "personId");
        Rules.optionalText(issuer, "issuer");
        values = List.copyOf(values);
    }

    @Override
    public String toString() {
        return "DocumentFact[" + documentId + ", values " + values.size() + "]";
    }
}
