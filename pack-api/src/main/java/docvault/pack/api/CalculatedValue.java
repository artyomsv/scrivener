package docvault.pack.api;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** A value that the pack calculated from other values. */
// holds content
public record CalculatedValue(UUID documentId, String fieldId, Money money, List<Step> steps) {

    public CalculatedValue {
        Objects.requireNonNull(documentId, "documentId");
        Rules.text(fieldId, "fieldId");
        Objects.requireNonNull(money, "money");
        steps = List.copyOf(steps);
    }

    @Override
    public String toString() {
        return "CalculatedValue[" + documentId + ", steps " + steps.size() + "]";
    }
}
