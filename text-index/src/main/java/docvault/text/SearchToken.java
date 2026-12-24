package docvault.text;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.analysis.tokenattributes.OffsetAttribute;
import org.apache.lucene.analysis.tokenattributes.PositionIncrementAttribute;

/** One entry of a chain: the term, its position in the row and its place in the text. */
// holds content
record SearchToken(String term, int position, int start, int end) {

    /** Runs the same chain as the index. */
    static List<SearchToken> read(TextAnalyzer analyzer, IndexField field, String text) {
        List<SearchToken> tokens = new ArrayList<>();
        try (TokenStream stream = analyzer.tokenStream(field.fieldName(), text)) {
            CharTermAttribute term = stream.addAttribute(CharTermAttribute.class);
            OffsetAttribute place = stream.addAttribute(OffsetAttribute.class);
            PositionIncrementAttribute step = stream.addAttribute(PositionIncrementAttribute.class);
            int position = -1;
            stream.reset();
            while (stream.incrementToken()) {
                position += step.getPositionIncrement();
                tokens.add(
                        new SearchToken(
                                term.toString(), position, place.startOffset(), place.endOffset()));
            }
            stream.end();
        } catch (IOException e) {
            throw new UncheckedIOException("a text in memory cannot fail", e);
        }
        return tokens;
    }

    /** Characters of the shorter one of term and original word. */
    int length(String text) {
        return Math.min(term.codePointCount(0, term.length()), text.codePointCount(start, end));
    }

    TextSpan place() {
        return new TextSpan(start, end - start);
    }

    SearchToken withPlace(TextSpan place) {
        return new SearchToken(term, position, place.start(), place.end());
    }

    boolean isAt(int wantedPosition, String wantedTerm) {
        return position == wantedPosition && term.equals(wantedTerm);
    }

    /** Never the term: it is content of a paper or of a question. */
    @Override
    public String toString() {
        return "SearchToken[" + term.length() + " characters]";
    }
}
