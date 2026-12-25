package docvault.service.document;

import docvault.pack.api.ValueType;
import docvault.text.NumberReader;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** The normal form of each type of value (docs/spec/05, section 9.2), as pure functions. */
public final class ValueParser {

    private static final Pattern PERCENT_SIGN = Pattern.compile("%\\s*+$");
    private static final Pattern FOUR_DIGITS = Pattern.compile("[0-9]{4}");

    private ValueParser() {}

    /** Reads what is printed on the paper, or what a person typed. */
    public static ParsedValue parse(ValueType type, String printed, PaperContext paper) {
        return switch (type) {
            case MONEY -> MoneyReader.read(printed, paper);
            case NUMBER -> ParsedValue.ofText(NumberReader.read(printed));
            case PERCENT -> ParsedValue.ofText(percent(printed));
            case DATE -> ParsedValue.ofText(DateReader.read(oneLine(printed), paper.currentYear()));
            case YEAR -> ParsedValue.ofText(year(oneLine(printed)));
            case TEXT -> ParsedValue.ofText(notEmpty(oneLine(printed)));
            case IDENTIFIER -> ParsedValue.ofText(notEmpty(identifier(printed)));
            case YES_NO -> ParsedValue.ofText(yesNo(oneLine(printed)));
        };
    }

    private static Optional<String> percent(String printed) {
        return NumberReader.read(PERCENT_SIGN.matcher(printed).replaceFirst(""));
    }

    private static Optional<String> year(String text) {
        return Optional.of(text).filter(year -> FOUR_DIGITS.matcher(year).matches());
    }

    private static String identifier(String printed) {
        return oneLine(printed).replace(" ", "").replace(".", "").toUpperCase(Locale.ROOT);
    }

    private static Optional<String> yesNo(String text) {
        return Optional.of(text).filter(word -> word.equals("true") || word.equals("false"));
    }

    private static Optional<String> notEmpty(String text) {
        return Optional.of(text).filter(form -> !form.isEmpty());
    }

    /** NFC, and one space for each white space, also for a line end. */
    private static String oneLine(String printed) {
        StringBuilder line = new StringBuilder(printed.length());
        boolean gap = false;
        for (char sign : Normalizer.normalize(printed, Normalizer.Form.NFC).toCharArray()) {
            if (Character.isWhitespace(sign) || Character.isSpaceChar(sign)) {
                gap = !line.isEmpty();
                continue;
            }
            if (gap) {
                line.append(' ');
                gap = false;
            }
            line.append(sign);
        }
        return line.toString();
    }
}
