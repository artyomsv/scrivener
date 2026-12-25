package docvault.service.document;

import java.util.Currency;
import java.util.Optional;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** The words and signs for a currency on a paper. */
final class Currencies {

    /** Three capital letters can be any word, so {@link #code} looks at them again. */
    static final String WORD =
            "\\p{Sc}|(?<!\\p{L})(?:[A-Z]{3}|[Ss]?Fr\\.?|Franken|[Ff]rancs|[Ee]uro)(?!\\p{L})";

    private static final Pattern WORDS = Pattern.compile(WORD);

    /**
     * No currency on a paper: CHE starts the number of each Swiss company, CHE and CHW are units of
     * account, and DEM is a German word in capital letters.
     */
    private static final Set<String> OTHER_WORDS = Set.of("CHE", "CHW", "DEM");

    /** Codes for gold, for tests and for "no currency" have no number of decimals. */
    private static final Set<String> CODES =
            Currency.getAvailableCurrencies().stream()
                    .filter(currency -> currency.getDefaultFractionDigits() >= 0)
                    .map(Currency::getCurrencyCode)
                    .filter(code -> !OTHER_WORDS.contains(code))
                    .collect(Collectors.toUnmodifiableSet());

    private Currencies() {}

    /** Empty for a word that is no currency, and for a sign of several ones, as the dollar sign. */
    static Optional<String> code(String word) {
        return switch (word) {
            case "Fr.", "Fr", "SFr.", "SFr", "sFr.", "sFr", "Franken", "Francs", "francs" ->
                    Optional.of("CHF");
            case "€", "Euro", "euro" -> Optional.of("EUR");
            default -> Optional.of(word).filter(CODES::contains);
        };
    }

    /** A sign of several currencies counts as another one. */
    static boolean showsOther(String pageText, String currency) {
        return WORDS.matcher(pageText)
                .results()
                .map(MatchResult::group)
                .anyMatch(word -> isOther(word, currency));
    }

    private static boolean isOther(String word, String currency) {
        return code(word).map(code -> !code.equals(currency)).orElse(isSign(word));
    }

    private static boolean isSign(String word) {
        return Character.getType(word.codePointAt(0)) == Character.CURRENCY_SYMBOL;
    }
}
