package docvault.text;

import docvault.text.SearchTextRefused.Reason;
import docvault.text.SearchWord.Alternative;
import java.util.ArrayList;
import java.util.List;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.BoostQuery;
import org.apache.lucene.search.DisjunctionMaxQuery;
import org.apache.lucene.search.PhraseQuery;
import org.apache.lucene.search.Query;

/**
 * Builds the query of part 05, section 16.1. There is no query language, so no text can be a wrong
 * query. The query fits page entries and document entries.
 */
public final class SearchQueryBuilder {

    /** L25, counted in UTF-16 units as in the browser. */
    public static final int MAX_LENGTH = 200;

    /** L25. The words of a phrase count too. */
    public static final int MAX_WORDS = 10;

    /** The scores of all alternatives count in full, not only the best one. */
    private static final float SUM = 1f;

    private final TextAnalyzer analyzer;

    public SearchQueryBuilder(TextAnalyzer analyzer) {
        this.analyzer = analyzer;
    }

    /**
     * All words and phrases must match in one entry.
     *
     * @throws SearchTextRefused if the text has no word or is above L25
     */
    public Query build(String typed) {
        BooleanQuery.Builder all = new BooleanQuery.Builder();
        for (List<Alternative> alternatives : groups(typed)) {
            all.add(group(alternatives), BooleanClause.Occur.MUST);
        }
        return all.build();
    }

    /** One list of alternatives for each word or phrase, for the query and for the hit finder. */
    List<List<Alternative>> groups(String typed) {
        String text = SearchText.pageForm(typed);
        if (text.length() > MAX_LENGTH || countWords(text) > MAX_WORDS) {
            throw new SearchTextRefused(Reason.TOO_LONG);
        }
        List<List<Alternative>> groups = new ArrayList<>();
        for (SearchText.Part part : SearchText.cut(text)) {
            List<Alternative> alternatives =
                    part.phrase()
                            ? SearchWord.ofPhrase(analyzer, part.text())
                            : SearchWord.ofWord(analyzer, part.text());
            if (!alternatives.isEmpty()) {
                groups.add(alternatives);
            }
        }
        if (groups.isEmpty()) {
            throw new SearchTextRefused(Reason.REQUIRED);
        }
        return groups;
    }

    /** A piece of only signs, for example {@code &}, is not a word. */
    private long countWords(String text) {
        return SearchText.words(text).stream()
                .filter(word -> !SearchToken.read(analyzer, IndexField.WORD, word).isEmpty())
                .count();
    }

    /**
     * The scores are added. A long word has many pieces, so its parts alone can score more than the
     * same word. In a sum the same word is still before a part, because it also has all pieces.
     */
    private static Query group(List<Alternative> alternatives) {
        List<Query> queries = new ArrayList<>();
        for (IndexText text : IndexText.values()) {
            for (Alternative alternative : alternatives) {
                Query row = row(text.fieldName(alternative.field()), alternative.row());
                queries.add(new BoostQuery(row, alternative.weight() * text.weight()));
            }
        }
        return new DisjunctionMaxQuery(queries, SUM);
    }

    private static Query row(String field, List<SearchToken> tokens) {
        PhraseQuery.Builder row = new PhraseQuery.Builder();
        for (SearchToken token : tokens) {
            row.add(new Term(field, token.term()), token.position());
        }
        return row.build();
    }
}
