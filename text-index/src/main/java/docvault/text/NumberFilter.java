package docvault.text;

import org.apache.lucene.analysis.FilteringTokenFilter;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;

import java.util.Optional;

/** Keeps only the words that are a number, in the normal form. */
final class NumberFilter extends FilteringTokenFilter {

    private final CharTermAttribute term = addAttribute(CharTermAttribute.class);

    NumberFilter(TokenStream words) {
        super(words);
    }

    @Override
    protected boolean accept() {
        Optional<String> number = NumberReader.read(term.toString());
        number.ifPresent(normalForm -> term.setEmpty().append(normalForm));
        return number.isPresent();
    }
}
