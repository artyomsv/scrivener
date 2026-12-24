package docvault.pack.api;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** A paper that the year needs. */
// holds content
public record ChecklistItem(
        String id,
        String nameKey,
        ItemState state,
        List<UUID> documentIds,
        boolean seenInPreviousYear) {

    public ChecklistItem {
        Rules.text(id, "id");
        Rules.text(nameKey, "nameKey");
        Objects.requireNonNull(state, "state");
        documentIds = List.copyOf(documentIds);
    }

    @Override
    public String toString() {
        return "ChecklistItem[documents " + documentIds.size() + "]";
    }
}
