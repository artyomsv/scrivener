package docvault.service.document;

import docvault.pack.api.Money;
import java.util.Optional;

/**
 * A value in the normal form of its type. If it is not clear, its state is UNCLEAR. It then has a
 * text only if there is exactly one reading, but a doubt about the currency.
 */
// holds content
public record ParsedValue(Optional<String> text, Optional<Money> money, boolean clear) {

    static final ParsedValue UNCLEAR = new ParsedValue(Optional.empty(), Optional.empty(), false);

    static ParsedValue ofText(Optional<String> text) {
        return text.map(form -> new ParsedValue(Optional.of(form), Optional.empty(), true))
                .orElse(UNCLEAR);
    }

    @Override
    public String toString() {
        return "ParsedValue[]";
    }
}
