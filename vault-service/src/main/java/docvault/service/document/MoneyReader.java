package docvault.service.document;

import docvault.pack.api.Money;
import docvault.text.NumberReader;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads an amount. Its currency stands before or after the number, or nowhere. */
final class MoneyReader {

    private static final Pattern BEFORE = Pattern.compile("^\\s*+(" + Currencies.WORD + ")");
    private static final Pattern AFTER = Pattern.compile("(" + Currencies.WORD + ")\\s*+$");

    private MoneyReader() {}

    /**
     * An amount without a currency has the one of the pack. This is a doubt if the page also shows
     * another currency.
     */
    static ParsedValue read(String printed, PaperContext paper) {
        for (Pattern place : new Pattern[] {BEFORE, AFTER}) {
            Matcher word = place.matcher(printed);
            if (word.find()) {
                String number = printed.substring(0, word.start()) + printed.substring(word.end());
                return Currencies.code(word.group(1))
                        .map(currency -> amount(number, currency, true))
                        .orElse(ParsedValue.UNCLEAR);
            }
        }
        String currency = paper.packCurrency();
        return amount(printed, currency, !Currencies.showsOther(paper.pageText(), currency));
    }

    private static ParsedValue amount(String number, String currency, boolean clear) {
        Optional<String> text = NumberReader.read(number);
        if (text.isEmpty()) {
            return ParsedValue.UNCLEAR;
        }
        Money money = new Money(new BigDecimal(text.get()), currency);
        return new ParsedValue(text, Optional.of(money), clear);
    }
}
