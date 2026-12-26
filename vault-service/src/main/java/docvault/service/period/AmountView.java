package docvault.service.period;

import docvault.pack.api.Money;
import docvault.service.web.FieldCode;
import docvault.service.web.Refusal;
import java.math.BigDecimal;
import java.util.regex.Pattern;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** An amount in a request and in an answer: a decimal text (docs/spec/03, section 8). */
// holds content
@Schema(
        name = "Money",
        requiredProperties = {"amount", "currency"})
public record AmountView(String amount, String currency) {

    private static final Pattern AMOUNT = Pattern.compile("-?[0-9]{1,12}(?:\\.[0-9]{1,2})?");

    static AmountView of(Money money) {
        return new AmountView(money.amount().toPlainString(), money.currency());
    }

    /**
     * The checked amount.
     *
     * @param packCurrency the only currency that the rules of the return can count
     */
    Money read(String packCurrency) {
        if (amount == null) {
            throw Refusal.ofField("amount", FieldCode.REQUIRED);
        }
        if (!AMOUNT.matcher(amount).matches()) {
            throw Refusal.ofField("amount", FieldCode.WRONG_FORMAT);
        }
        if (currency == null) {
            throw Refusal.ofField("currency", FieldCode.REQUIRED);
        }
        if (!currency.equals(packCurrency)) {
            throw Refusal.ofField("currency", FieldCode.NOT_ALLOWED);
        }
        return new Money(new BigDecimal(amount), currency);
    }

    @Override
    public String toString() {
        return "AmountView[]";
    }
}
