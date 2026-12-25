package docvault.service.ai;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.regex.Pattern;

/** Reads the texts of the configuration. A text of another form gives nothing, and no message. */
final class Values {

    /** Up to CHF 99,999 per million tokens, so a product with a number of tokens fits a long. */
    private static final Pattern MICROS = Pattern.compile("0|[1-9][0-9]{0,10}");

    private static final Pattern TOKENS = Pattern.compile("[1-9][0-9]{0,8}");

    private static final Pattern RATIO = Pattern.compile("[0-9]{1,2}(?:\\.[0-9]{1,2})?");

    private Values() {}

    static OptionalLong micros(String text) {
        return MICROS.matcher(text).matches()
                ? OptionalLong.of(Long.parseLong(text))
                : OptionalLong.empty();
    }

    static OptionalInt tokens(String text) {
        return TOKENS.matcher(text).matches()
                ? OptionalInt.of(Integer.parseInt(text))
                : OptionalInt.empty();
    }

    /** It is no money, so it may have a fraction. */
    static Optional<BigDecimal> ratio(String text) {
        return RATIO.matcher(text).matches()
                ? Optional.of(new BigDecimal(text)).filter(number -> number.signum() > 0)
                : Optional.empty();
    }

    static Optional<Boolean> yesOrNo(String text) {
        return switch (text) {
            case "true" -> Optional.of(true);
            case "false" -> Optional.of(false);
            default -> Optional.empty();
        };
    }

    static <E extends Enum<E>> Optional<E> constant(Class<E> type, String text) {
        return Arrays.stream(type.getEnumConstants())
                .filter(value -> value.name().equals(text))
                .findFirst();
    }

    static Optional<LocalDate> date(String text) {
        try {
            return Optional.of(LocalDate.parse(text));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    /**
     * A date on which a person did something. Tomorrow is good too, because the day of the person
     * can start before the day in UTC.
     */
    static Optional<LocalDate> pastDate(String text, LocalDate today) {
        return date(text).filter(date -> !date.isAfter(today.plusDays(1)));
    }

    /** An address of a page. A login, a query or a fragment can hold a key, so it has none. */
    static boolean isPlainAddress(String text) {
        try {
            URI address = new URI(text);
            return "https".equals(address.getScheme())
                    && address.getHost() != null
                    && address.getRawUserInfo() == null
                    && address.getRawQuery() == null
                    && address.getRawFragment() == null;
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
