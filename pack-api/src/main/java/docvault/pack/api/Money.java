package docvault.pack.api;

import java.math.BigDecimal;
import java.util.Objects;

/** An exact amount. The currency is a code of three letters. */
// holds content
public record Money(BigDecimal amount, String currency) {

    public Money {
        Objects.requireNonNull(amount, "amount");
        Rules.text(currency, "currency");
        Rules.check(currency.matches("[A-Z]{3}"), "currency is no code of three letters");
    }

    @Override
    public String toString() {
        return "Money[]";
    }
}
