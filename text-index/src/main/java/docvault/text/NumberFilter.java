package docvault.text;

import java.util.Optional;
import java.util.regex.Pattern;
import org.apache.lucene.analysis.FilteringTokenFilter;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;

/**
 * Keeps only the words that are a number, in the normal form. Decimals that are only zeros are left
 * out, so {@code 100}, {@code 100.00} and {@code 100.--} have one entry.
 */
final class NumberFilter extends FilteringTokenFilter {

    private static final Pattern ZERO_DECIMALS = Pattern.compile("\\.0++$");

    private final CharTermAttribute term = addAttribute(CharTermAttribute.class);

    NumberFilter(TokenStream words) {
        super(words);
    }

    @Override
    protected boolean accept() {
        Optional<String> number = NumberReader.read(term.toString());
        number.map(NumberFilter::entry).ifPresent(entry -> term.setEmpty().append(entry));
        return number.isPresent();
    }

    private static String entry(String normalForm) {
        return ZERO_DECIMALS.matcher(normalForm).replaceFirst("");
    }
}
