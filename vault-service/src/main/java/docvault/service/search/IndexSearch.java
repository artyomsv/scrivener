package docvault.service.search;

import docvault.text.TextAnalyzer;
import java.io.IOException;
import org.apache.lucene.search.IndexSearcher;

/** One question to an index. It is short: the lock of the vault waits for it. */
@FunctionalInterface
public interface IndexSearch<T> {

    /**
     * Asks and gives the answer.
     *
     * @param searcher only for this work. The answer must not hold it
     * @param analyzer of this index, for the query and the places. Its buffers hold the typed words
     *     and end with the index
     */
    T in(IndexSearcher searcher, TextAnalyzer analyzer) throws IOException;
}
