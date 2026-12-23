package docvault.text;

import org.apache.lucene.analysis.TokenFilter;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.analysis.tokenattributes.PositionIncrementAttribute;
import org.apache.lucene.util.AttributeSource;

import java.io.IOException;

/**
 * Cuts each word into all its pieces of 3 characters. The free position between two words is the
 * reason that a row of pieces matches only inside one word.
 */
final class PartFilter extends TokenFilter {

    static final int PIECE_LENGTH = 3;

    private static final int[] NO_WORD = {};

    private final CharTermAttribute term = addAttribute(CharTermAttribute.class);
    private final PositionIncrementAttribute position =
            addAttribute(PositionIncrementAttribute.class);

    /** Code points, so that no piece holds half of a character. */
    private int[] word = NO_WORD;

    private AttributeSource.State wordState;
    private int next;

    PartFilter(TokenStream words) {
        super(words);
    }

    @Override
    public boolean incrementToken() throws IOException {
        while (next + PIECE_LENGTH > word.length) {
            if (!input.incrementToken()) {
                return false;
            }
            word = term.toString().codePoints().toArray();
            wordState = captureState();
            next = 0;
        }
        restoreState(wordState);
        term.setEmpty().append(new String(word, next, PIECE_LENGTH));
        position.setPositionIncrement(next == 0 ? 2 : 1);
        next++;
        return true;
    }

    @Override
    public void reset() throws IOException {
        super.reset();
        word = NO_WORD;
        next = 0;
    }
}
