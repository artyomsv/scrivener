package docvault.pack.api;

import java.util.Objects;
import java.util.Optional;

/** What the user typed in, because no paper says it. */
// holds content
public record OwnEntry(
        String fieldId, Optional<Money> amount, Optional<String> text, Optional<String> note) {

    public OwnEntry {
        Rules.text(fieldId, "fieldId");
        Objects.requireNonNull(amount, "amount");
        Rules.optionalText(text, "text");
        Rules.optionalText(note, "note");
    }

    @Override
    public String toString() {
        return "OwnEntry[]";
    }
}
