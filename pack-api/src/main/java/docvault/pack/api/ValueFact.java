package docvault.pack.api;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A value of a document. It names a person only if this is another one than that of the document.
 * Values with the same row are from one line of the paper. The text is empty only for an UNCLEAR
 * value that nobody could read.
 */
// holds content
public record ValueFact(
        UUID valueId,
        String fieldId,
        ValueType type,
        String text,
        Optional<Money> money,
        ValueState state,
        Optional<UUID> personId,
        Optional<Integer> row) {

    public ValueFact {
        Objects.requireNonNull(valueId, "valueId");
        Rules.text(fieldId, "fieldId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(money, "money");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(personId, "personId");
        Objects.requireNonNull(row, "row");
        Rules.check(!text.isBlank() || state == ValueState.UNCLEAR, "text is empty");
        Rules.check(money.isEmpty() || type == ValueType.MONEY, "money belongs only to type MONEY");
    }

    @Override
    public String toString() {
        return "ValueFact[" + valueId + "]";
    }
}
