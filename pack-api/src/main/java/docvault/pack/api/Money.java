package docvault.pack.api;

import java.math.BigDecimal;
import java.util.Objects;

/** An exact amount. The currency is a code of three letters. */
// holds content
public record Money(BigDecimal amount, String currency) {

    public Money {
        Objects.requireNonNull(amount, "amount");
        Rules.currency(currency);
    }

    @Override
    public String toString() {
        return "Money[]";
    }
}
