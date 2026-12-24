package docvault.pack.api;

import java.util.List;
import java.util.UUID;

/** A paper that goes with the form. */
// holds content
public record Attachment(String id, String nameKey, List<UUID> documentIds, boolean required) {

    public Attachment {
        Rules.text(id, "id");
        Rules.text(nameKey, "nameKey");
        documentIds = List.copyOf(documentIds);
    }

    @Override
    public String toString() {
        return "Attachment[documents " + documentIds.size() + "]";
    }
}
