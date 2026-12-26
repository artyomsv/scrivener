package docvault.service.search;

import docvault.service.document.DocumentId;
import docvault.text.IndexField;
import docvault.text.IndexText;
import docvault.text.TextAnalyzer;
import java.io.IOException;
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
import org.apache.lucene.index.Term;
import org.apache.lucene.index.TieredMergePolicy;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.SearcherFactory;
import org.apache.lucene.search.SearcherManager;
import org.apache.lucene.store.ByteBuffersDataOutput;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.SingleInstanceLockFactory;
import org.apache.lucene.util.BytesRef;

/**
 * The entries of one vault in Lucene, only in memory (docs/spec/05, section 14). The settings are
 * those that were measured (section 14.7). {@link VaultIndex} says who may use it and when.
 */
final class LuceneIndex {

    /** {@code d:<documentId>} or {@code p:<uploadId>:<page>}. */
    static final String KEY = "key";

    /** The document of an entry. A search with filters limits the pages by it. */
    static final String DOCUMENT = "document";

    static final String CATALOGUE_ENTRY = "entry";
    static final String PAGE_SET_VERSION = "pageSetVersion";
    static final String PAGE_TEXT = "text";

    private static final int WRITER_BUFFER_MIB = 16;
    private static final int MOST_SEGMENTS = 10;

    /** The blocks of a file grow from 1 KiB to 256 KiB. Larger ones, as usual, waste memory. */
    private static final int SMALLEST_BLOCK_BITS = 10;

    private static final int LARGEST_BLOCK_BITS = 18;

    /** One for each index: it keeps the last texts of each thread until it is closed. */
    private final TextAnalyzer analyzer = new TextAnalyzer();

    private final Directory files =
            new ByteBuffersDirectory(
                    new SingleInstanceLockFactory(),
                    LuceneIndex::newFile,
                    ByteBuffersDirectory.OUTPUT_AS_MANY_BUFFERS);

    private final IndexWriter writer;
    private final SearcherManager searchers;

    /** An empty index. */
    LuceneIndex() throws IOException {
        writer = new IndexWriter(files, settings(analyzer));
        searchers = new SearcherManager(writer, new WithoutCache());
    }

    static ByteBuffersDataOutput newFile() {
        return new ByteBuffersDataOutput(
                SMALLEST_BLOCK_BITS,
                LARGEST_BLOCK_BITS,
                ByteBuffersDataOutput.ALLOCATE_BB_ON_HEAP,
                ByteBuffersDataOutput.NO_REUSE);
    }

    private static IndexWriterConfig settings(TextAnalyzer analyzer) {
        TieredMergePolicy merges = new TieredMergePolicy();
        merges.setSegmentsPerTier(MOST_SEGMENTS);
        merges.setNoCFSRatio(1);
        ConcurrentMergeScheduler oneThread = new ConcurrentMergeScheduler();
        oneThread.setMaxMergesAndThreads(2, 1);
        return new IndexWriterConfig(analyzer)
                .setRAMBufferSizeMB(WRITER_BUFFER_MIB)
                .setUseCompoundFile(true)
                .setMergePolicy(merges)
                .setMergeScheduler(oneThread);
    }

    /** Adds the entry or replaces the one with the same key. */
    void put(CatalogueEntry entry) throws IOException {
        Document document = entryOf(entry.documentId());
        document.add(new StoredField(CATALOGUE_ENTRY, CatalogueJson.write(entry)));
        addText(document, IndexText.NAME, entry.name());
        entry.issuer()
                .flatMap(CatalogueEntry.Attribute::value)
                .ifPresent(issuer -> addText(document, IndexText.ISSUER, issuer));
        replace("d:" + entry.documentId().value(), document);
    }

    /** Adds the entry or replaces the one with the same key. */
    void put(PageEntry page) throws IOException {
        Document document = entryOf(page.documentId());
        document.add(new StoredField(PAGE_SET_VERSION, page.pageSetVersion()));
        document.add(new StoredField(PAGE_TEXT, page.text()));
        addText(document, IndexText.PAGE, page.text());
        replace("p:" + page.uploadId().value() + ":" + page.page(), document);
    }

    /** Deletes the entry of the document and those of its pages. */
    void delete(DocumentId document) throws IOException {
        writer.deleteDocuments(new Term(DOCUMENT, document.value().toString()));
    }

    /** Each search from now on sees all changes. */
    void refresh() throws IOException {
        searchers.maybeRefreshBlocking();
    }

    <T> T search(IndexSearch<T> search) throws IOException {
        IndexSearcher searcher = searchers.acquire();
        try {
            return search.in(searcher, analyzer);
        } finally {
            searchers.release(searcher);
        }
    }

    /** Stops the merges and forgets all files. Nothing is saved. */
    void close() throws IOException {
        try (analyzer;
                files) {
            try {
                searchers.close();
            } finally {
                writer.rollback();
            }
        }
    }

    private static Document entryOf(DocumentId owner) {
        String id = owner.value().toString();
        Document document = new Document();
        document.add(new StringField(DOCUMENT, id, Field.Store.YES));
        // A search counts and groups by document without reading the stored texts.
        document.add(new SortedDocValuesField(DOCUMENT, new BytesRef(id)));
        return document;
    }

    private static void addText(Document document, IndexText kind, String text) {
        for (IndexField field : IndexField.values()) {
            document.add(new TextField(kind.fieldName(field), text, Field.Store.NO));
        }
    }

    private void replace(String key, Document document) throws IOException {
        document.add(new StringField(KEY, key, Field.Store.YES));
        writer.updateDocument(new Term(KEY, key), document);
    }

    /**
     * Lucene has one cache of queries for the whole process. It would keep the words of a search
     * after the lock, and its memory would count for no vault.
     */
    private static final class WithoutCache extends SearcherFactory {

        @Override
        public IndexSearcher newSearcher(IndexReader reader, IndexReader previousReader) {
            IndexSearcher searcher = new IndexSearcher(reader);
            searcher.setQueryCache(null);
            return searcher;
        }
    }
}
