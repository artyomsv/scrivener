import com.google.gson.Gson;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.SortedDocValuesField;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.ConcurrentMergeScheduler;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.MultiTerms;
import org.apache.lucene.index.PostingsEnum;
import org.apache.lucene.index.Term;
import org.apache.lucene.index.Terms;
import org.apache.lucene.index.TermsEnum;
import org.apache.lucene.index.TieredMergePolicy;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.SearcherManager;
import org.apache.lucene.store.Directory;
import org.apache.lucene.util.BytesRef;

/** One index in memory, as in part 05, section 14: writer, searcher and catalogue. */
final class VaultIndex implements AutoCloseable {
    /**
     * FULL: field "part" over the full text, as specified. WORDS: pieces only from the list of different words, one
     * small entry per word. NONE: no pieces, a part is searched by going through the word list of Lucene.
     */
    enum Form { FULL, WORDS, NONE }

    final Form form;
    final Directory directory;
    final Analyzer analyzer = Fields.analyzer();
    final Map<String, Catalogue.Entry> catalogue = new HashMap<>();
    final SearcherManager searchers;
    private final IndexWriter writer;

    VaultIndex(Directory directory, Form form) throws IOException {
        this.directory = directory;
        this.form = form;
        TieredMergePolicy merges = new TieredMergePolicy();
        merges.setSegmentsPerTier(10);
        merges.setNoCFSRatio(1);
        ConcurrentMergeScheduler oneThread = new ConcurrentMergeScheduler();
        oneThread.setMaxMergesAndThreads(2, 1);
        writer = new IndexWriter(directory, new IndexWriterConfig(analyzer)
                .setRAMBufferSizeMB(16)
                .setUseCompoundFile(true)
                .setMergePolicy(merges)
                .setMergeScheduler(oneThread));
        searchers = new SearcherManager(writer, null);
    }

    void addDocument(Catalogue.Entry entry) throws IOException {
        Document document = new Document();
        document.add(new StringField("key", "d:" + entry.documentId(), Field.Store.NO));
        document.add(new StoredField("entry", new Gson().toJson(entry)));
        addText(document, entry.documentId(), entry.name() + "\n" + entry.issuer());
        writer.updateDocument(new Term("key", "d:" + entry.documentId()), document);
        catalogue.put(entry.documentId(), entry);
    }

    void addPage(Catalogue.Entry entry, int page, String text) throws IOException {
        String key = "p:" + entry.uploadId() + ":" + page;
        Document document = new Document();
        document.add(new StringField("key", key, Field.Store.NO));
        document.add(new StoredField("page", page));
        document.add(new StoredField("pageSetVersion", 1));
        document.add(new StoredField("text", text));
        addText(document, entry.documentId(), Fields.joinLines(text));
        writer.updateDocument(new Term("key", key), document);
    }

    private void addText(Document document, String documentId, String text) {
        document.add(new StringField("doc", documentId, Field.Store.NO));
        document.add(new SortedDocValuesField("doc", new BytesRef(documentId)));
        document.add(new TextField("word", text, Field.Store.NO));
        document.add(new TextField("stem", text, Field.Store.NO));
        document.add(new TextField("number", text, Field.Store.NO));
        if (form == Form.FULL) {
            document.add(new TextField("part", text, Field.Store.NO));
        }
    }

    /** Form WORDS: one entry per different word. Called once, after all pages. */
    void addWordList() throws IOException {
        searchers.maybeRefreshBlocking();
        IndexSearcher searcher = searchers.acquire();
        try {
            TermsEnum words = MultiTerms.getTerms(searcher.getIndexReader(), "word").iterator();
            for (BytesRef word = words.next(); word != null; word = words.next()) {
                if (word.utf8ToString().codePointCount(0, word.utf8ToString().length()) < 3) {
                    continue;
                }
                Document document = new Document();
                document.add(new StringField("key", "w:" + word.utf8ToString(), Field.Store.NO));
                document.add(new SortedDocValuesField("w", BytesRef.deepCopyOf(word)));
                document.add(new TextField("part", word.utf8ToString(), Field.Store.NO));
                writer.addDocument(document);
            }
        } finally {
            searchers.release(searcher);
        }
    }

    void commit() throws IOException {
        writer.commit();
        searchers.maybeRefreshBlocking();
    }

    void finishMerges() throws IOException {
        writer.commit();
        writer.maybeMerge();
        ((ConcurrentMergeScheduler) writer.getConfig().getMergeScheduler()).sync();
        commit();
        writer.deleteUnusedFiles();
    }

    void readCatalogue() throws IOException {
        IndexSearcher searcher = searchers.acquire();
        try {
            IndexReader reader = searcher.getIndexReader();
            Gson gson = new Gson();
            TermsEnum keys = MultiTerms.getTerms(reader, "key").iterator();
            if (keys.seekCeil(new BytesRef("d:")) == TermsEnum.SeekStatus.END) {
                return;
            }
            PostingsEnum places = null;
            for (BytesRef key = keys.term(); key != null && key.utf8ToString().startsWith("d:"); key = keys.next()) {
                places = keys.postings(places, PostingsEnum.NONE);
                int place = places.nextDoc();
                String json = searcher.storedFields().document(place, Set.of("entry")).get("entry");
                Catalogue.Entry entry = gson.fromJson(json, Catalogue.Entry.class);
                catalogue.put(entry.documentId(), entry);
            }
        } finally {
            searchers.release(searcher);
        }
    }

    /** Different terms and all terms of each field, and the number of segments. */
    String describe() throws IOException {
        IndexSearcher searcher = searchers.acquire();
        try {
            IndexReader reader = searcher.getIndexReader();
            List<String> parts = new ArrayList<>();
            parts.add("entries=" + reader.numDocs() + " segments=" + reader.leaves().size());
            for (String field : List.of("word", "stem", "part", "number")) {
                Terms terms = MultiTerms.getTerms(reader, field);
                if (terms == null) {
                    continue;
                }
                long different = 0;
                TermsEnum each = terms.iterator();
                while (each.next() != null) {
                    different++;
                }
                parts.add(field + "_different=" + different + " " + field + "_all=" + terms.getSumTotalTermFreq());
            }
            return String.join(" ", parts);
        } finally {
            searchers.release(searcher);
        }
    }

    /** Replaced entries stay in the files until a merge removes them. */
    String deleted() throws IOException {
        IndexSearcher searcher = searchers.acquire();
        try {
            IndexReader reader = searcher.getIndexReader();
            return "entries=" + reader.numDocs() + " replaced_but_kept=" + reader.numDeletedDocs() + " segments="
                    + reader.leaves().size();
        } finally {
            searchers.release(searcher);
        }
    }

    long bytes() throws IOException {
        long sum = 0;
        for (String name : directory.listAll()) {
            sum += directory.fileLength(name);
        }
        return sum;
    }

    @Override
    public void close() throws IOException {
        searchers.close();
        writer.close();
    }
}
