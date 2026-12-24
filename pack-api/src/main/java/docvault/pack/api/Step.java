package docvault.pack.api;

import java.util.List;
import java.util.Objects;

/** One step of a calculation. */
// holds content
public record Step(String labelKey, String operation, List<Operand> operands, Money result) {

    public Step {
        Rules.text(labelKey, "labelKey");
        Rules.text(operation, "operation");
        operands = List.copyOf(operands);
        Objects.requireNonNull(result, "result");
    }

    @Override
    public String toString() {
        return "Step[operands " + operands.size() + "]";
    }
}
