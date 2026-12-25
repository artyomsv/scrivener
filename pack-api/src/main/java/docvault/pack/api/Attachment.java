package docvault.pack.api;

import java.util.List;
import java.util.UUID;

/** A paper that goes with the form. It has rows only if the form asks for a list. */
// holds content
public record Attachment(
        String id, String nameKey, List<UUID> documentIds, boolean required, List<ListRow> rows) {

    public Attachment {
        Rules.text(id, "id");
        Rules.text(nameKey, "nameKey");
        documentIds = List.copyOf(documentIds);
        rows = List.copyOf(rows);
        Rules.check(
                rows.stream()
                        .flatMap(row -> row.documentId().stream())
                        .allMatch(documentIds::contains),
                "rows name another document");
    }

    @Override
    public String toString() {
        return "Attachment[documents " + documentIds.size() + ", rows " + rows.size() + "]";
    }
}
