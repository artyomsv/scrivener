import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.DocValues;
import org.apache.lucene.index.LeafReaderContext;
import org.apache.lucene.index.SortedDocValues;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.BoostQuery;
import org.apache.lucene.search.ConstantScoreQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.PhraseQuery;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.Scorable;
import org.apache.lucene.search.ScoreMode;
import org.apache.lucene.search.SimpleCollector;
import org.apache.lucene.search.TermInSetQuery;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.WildcardQuery;
import org.apache.lucene.util.BytesRef;

/** One search of part 05, section 16: groups, weights, hits by document, places in the best pages. */
final class Search {
    record Answer(int documents, int pages, int places) {}

    private static final class Hits {
        int pages;
        float best;
        final List<float[]> top = new ArrayList<>(); // score, entry number as float bits
    }

    private final VaultIndex index;

    Search(VaultIndex index) {
        this.index = index;
    }

    Answer run(String text) throws IOException {
        IndexSearcher searcher = index.searchers.acquire();
        try {
            Map<String, Hits> hits = collect(searcher, query(searcher, text));
            List<Hits> best = hits.values().stream()
                    .sorted(Comparator.comparing((Hits one) -> -one.best)).limit(50).toList();
            int places = 0;
            for (Hits one : best) {
                for (float[] page : one.top) {
                    Document stored = searcher.storedFields().document(Float.floatToRawIntBits(page[1]));
                    places += stored.get("text") == null ? 0 : places(stored.get("text"), text);
                }
            }
            return new Answer(hits.size(), hits.values().stream().mapToInt(one -> one.pages).sum(), places);
        } finally {
            index.searchers.release(searcher);
        }
    }

    boolean finds(String text, String documentId) throws IOException {
        IndexSearcher searcher = index.searchers.acquire();
        try {
            return collect(searcher, query(searcher, text)).containsKey(documentId);
        } finally {
            index.searchers.release(searcher);
        }
    }

    private Query query(IndexSearcher searcher, String text) throws IOException {
        BooleanQuery.Builder all = new BooleanQuery.Builder();
        for (String word : text.split(" ")) {
            all.add(group(searcher, word), BooleanClause.Occur.MUST);
        }
        return all.build();
    }

    private Query group(IndexSearcher searcher, String word) throws IOException {
        BooleanQuery.Builder any = new BooleanQuery.Builder();
        List<String> words = Fields.terms(index.analyzer, "word", word);
        add(any, phrase("word", words), 8);
        List<String> numbers = Fields.terms(index.analyzer, "number", word);
        if (Character.isDigit(word.charAt(0)) && numbers.size() == 1) {
            add(any, new TermQuery(new Term("number", numbers.getFirst())), 8);
        }
        List<String> stems = Fields.terms(index.analyzer, "stem", word);
        if (word.chars().anyMatch(Character::isLetter) && words.size() == 1) {
            add(any, new TermQuery(new Term("stem", stems.getFirst())), 4);
            if (words.getFirst().length() >= 3) {
                add(any, part(searcher, words.getFirst()), 1);
            }
            if (stems.getFirst().length() >= 5) {
                add(any, part(searcher, Fields.fold(stems.getFirst())), 0.5f);
            }
        }
        return any.build();
    }

    private static void add(BooleanQuery.Builder any, Query query, float weight) {
        any.add(new BoostQuery(query, weight), BooleanClause.Occur.SHOULD);
    }

    private static Query phrase(String field, List<String> terms) {
        return new PhraseQuery(field, terms.toArray(String[]::new));
    }

    private Query part(IndexSearcher searcher, String word) throws IOException {
        if (index.form == VaultIndex.Form.NONE) {
            return new WildcardQuery(new Term("word", "*" + word + "*"));
        }
        Query pieces = phrase("part", Fields.terms(index.analyzer, "part", word));
        if (index.form == VaultIndex.Form.FULL) {
            return pieces;
        }
        List<BytesRef> words = new ArrayList<>();
        searcher.search(new ConstantScoreQuery(pieces), new SimpleCollector() {
            private SortedDocValues values;

            @Override
            protected void doSetNextReader(LeafReaderContext leaf) throws IOException {
                values = DocValues.getSorted(leaf.reader(), "w");
            }

            @Override
            public void collect(int entry) throws IOException {
                if (values.advanceExact(entry)) {
                    words.add(BytesRef.deepCopyOf(values.lookupOrd(values.ordValue())));
                }
            }

            @Override
            public ScoreMode scoreMode() {
                return ScoreMode.COMPLETE_NO_SCORES;
            }
        });
        return new TermInSetQuery("word", words);
    }

    private static Map<String, Hits> collect(IndexSearcher searcher, Query query) throws IOException {
        Map<String, Hits> result = new HashMap<>();
        searcher.search(query, new SimpleCollector() {
            private SortedDocValues documents;
            private Hits[] known;
            private Scorable scorer;
            private int base;

            @Override
            protected void doSetNextReader(LeafReaderContext leaf) throws IOException {
                documents = DocValues.getSorted(leaf.reader(), "doc");
                known = new Hits[documents.getValueCount()];
                base = leaf.docBase;
            }

            @Override
            public void setScorer(Scorable one) {
                scorer = one;
            }

            @Override
            public void collect(int entry) throws IOException {
                if (!documents.advanceExact(entry)) {
                    return;
                }
                int number = documents.ordValue();
                if (known[number] == null) {
                    known[number] = result.computeIfAbsent(documents.lookupOrd(number).utf8ToString(), id -> new Hits());
                }
                Hits hits = known[number];
                float score = scorer.score();
                hits.pages++;
                hits.best = Math.max(hits.best, score);
                hits.top.add(new float[] {score, Float.intBitsToFloat(base + entry)});
                hits.top.sort(Comparator.comparing((float[] page) -> -page[0]));
                if (hits.top.size() > 3) {
                    hits.top.removeLast();
                }
            }

            @Override
            public ScoreMode scoreMode() {
                return ScoreMode.COMPLETE;
            }
        });
        return result;
    }

    /** Runs the same chains over the stored text and counts the places, max 50 per page. */
    private int places(String page, String text) throws IOException {
        String joined = Fields.joinLines(page);
        List<String> words = Fields.terms(index.analyzer, "word", joined);
        List<String> stems = Fields.terms(index.analyzer, "stem", joined);
        List<String> numbers = Fields.terms(index.analyzer, "number", joined);
        int found = 0;
        for (String one : text.split(" ")) {
            String folded = Fields.fold(one);
            found += (int) words.stream().filter(word -> word.contains(folded)).count();
            for (String stem : Fields.terms(index.analyzer, "stem", one)) {
                found += (int) stems.stream().filter(stem::equals).count();
            }
            for (String number : Fields.terms(index.analyzer, "number", one)) {
                found += (int) numbers.stream().filter(number::equals).count();
            }
        }
        return Math.min(found, 50);
    }
}
