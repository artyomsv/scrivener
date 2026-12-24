package docvault.pack.api;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** A question for the user about the papers of a year. */
// holds content
public record Finding(
        String id, String kind, String textKey, List<UUID> valueIds, List<UUID> documentIds) {

    static final Set<String> KINDS = Set.of("MISSING_PAPER", "LARGE_CHANGE", "POSSIBLE_DEDUCTION");

    public Finding {
        Rules.text(id, "id");
        Rules.text(kind, "kind");
        Rules.text(textKey, "textKey");
        valueIds = List.copyOf(valueIds);
        documentIds = List.copyOf(documentIds);
        Rules.check(KINDS.contains(kind), "kind is not a known word");
    }

    @Override
    public String toString() {
        return "Finding[values " + valueIds.size() + ", documents " + documentIds.size() + "]";
    }
}
