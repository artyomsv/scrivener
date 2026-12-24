package docvault.pack.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** A document of the year with its values. */
// holds content
public record DocumentFact(
        UUID documentId,
        String documentTypeId,
        Optional<UUID> personId,
        Optional<String> issuer,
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
