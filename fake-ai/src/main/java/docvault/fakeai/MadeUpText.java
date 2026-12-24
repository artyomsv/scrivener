package docvault.fakeai;

import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Refuses a text that could look real: each text has the mark TEST- or CANARY-, and its amounts are
 * 0.00 or 0.01. An amount is a number beside a currency, or a number with a point or comma and two
 * digits. Dates such as 01.01.1970 are no amount.
 */
final class MadeUpText {

    private static final Pattern MARK = Pattern.compile("(TEST|CANARY)-");
    private static final Pattern AMOUNT =
            Pattern.compile(
                    "(?:CHF|EUR|USD|Fr\\.)\\s*(?<named>-?\\d[\\d'’]*(?:[.,]\\d+)?)"
                            + "|(?<![\\d.,'’])(?<plain>\\d[\\d'’]*[.,]\\d{2})(?![.,]?\\d)"
                            + "|(?<before>\\d[\\d'’]*(?:[.,]\\d+)?)(?=\\s*(?:CHF|EUR|USD|Fr\\.))");
    private static final Pattern PERMITTED = Pattern.compile("0[.,]0[01]");

    private MadeUpText() {}

    static void check(String text) {
        if (!MARK.matcher(text).find()) {
            throw new IllegalArgumentException("No TEST- or CANARY- in: " + text);
        }
        Matcher amounts = AMOUNT.matcher(text);
        while (amounts.find()) {
            String amount =
                    Stream.of("named", "plain", "before")
                            .map(amounts::group)
                            .filter(Objects::nonNull)
                            .findFirst()
                            .orElseThrow();
            if (!PERMITTED.matcher(amount).matches()) {
                throw new IllegalArgumentException("Amount " + amount + " is not 0.00 or 0.01");
            }
        }
    }
}
