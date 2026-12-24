package docvault.pack.api;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** One number of a step: an amount, or a plain number such as days, km or percent. */
// holds content
public record Operand(
        Optional<UUID> valueId,
        Optional<String> constantId,
        Optional<String> refId,
        Optional<Money> money,
        Optional<BigDecimal> number) {

    public Operand {
        Objects.requireNonNull(valueId, "valueId");
        Rules.optionalText(constantId, "constantId");
        Rules.optionalText(refId, "refId");
        Objects.requireNonNull(money, "money");
        Objects.requireNonNull(number, "number");
        Rules.check(money.isPresent() != number.isPresent(), "exactly one of money and number");
    }

    @Override
    public String toString() {
        return "Operand[]";
    }
}
