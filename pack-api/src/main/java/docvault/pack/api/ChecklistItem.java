package docvault.pack.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A paper that the year needs.
 *
 * @param personId whose paper it is. Empty for a paper of the whole year, and when no paper says it
 * @param issuer as it stands on the paper. Empty when one item holds the papers of all issuers
 */
// holds content
public record ChecklistItem(
        String id,
        String nameKey,
        ItemState state,
        List<UUID> documentIds,
        boolean seenInPreviousYear,
        Optional<UUID> personId,
        Optional<String> issuer) {

    public ChecklistItem {
        Rules.text(id, "id");
        Rules.text(nameKey, "nameKey");
        Objects.requireNonNull(state, "state");
        documentIds = List.copyOf(documentIds);
        Objects.requireNonNull(personId, "personId");
        Rules.optionalText(issuer, "issuer");
    }

    @Override
    public String toString() {
        return "ChecklistItem[documents " + documentIds.size() + "]";
    }
}
