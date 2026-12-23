package docvault.text;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.LowerCaseFilter;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.de.GermanLightStemFilter;
import org.apache.lucene.analysis.de.GermanNormalizationFilter;
import org.apache.lucene.analysis.standard.StandardTokenizer;

import java.io.Reader;

/** The chains of part 05, section 15.3. No chain removes stop words. */
public final class TextAnalyzer extends Analyzer {

    /**
     * Raise it with each change of a chain, of the entry format or of the main version of Lucene. A
     * stored index with another number is built again.
     */
    public static final int INDEX_VERSION = 1;

    static final int MAX_WORD_LENGTH = 100;

    public TextAnalyzer() {
        super(PER_FIELD_REUSE_STRATEGY);
    }

    @Override
    protected Reader initReader(String fieldName, Reader reader) {
        Reader joined = new MappedReader(reader, LineJoin::join);
        return IndexField.of(fieldName) == IndexField.NUMBER
                ? new MappedReader(joined, NumberGroups::connect)
                : joined;
    }

    @Override
    protected TokenStreamComponents createComponents(String fieldName) {
        StandardTokenizer words = new StandardTokenizer();
        words.setMaxTokenLength(MAX_WORD_LENGTH);
        return new TokenStreamComponents(words, chain(IndexField.of(fieldName), words));
    }

    private static TokenStream chain(IndexField field, TokenStream words) {
        return switch (field) {
            case WORD -> new FoldFilter(words);
            case STEM ->
                    new GermanLightStemFilter(
                            new GermanNormalizationFilter(new LowerCaseFilter(words)));
            case PART -> new PartFilter(new FoldFilter(words));
            case NUMBER -> new NumberFilter(words);
        };
    }
}
