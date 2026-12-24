package docvault.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.junit.jupiter.api.Test;

/**
 * Part 05, section 16.3: a page that Lucene finds always has a place, and no other page has one.
 * The pages are random rows of hard words.
 */
class HitFinderIndexTest {

    private static final int PAGES = 1000;

    private static final List<String> WORDS =
            List.of(
                    "Kinderbetreuungskosten",
                    "Kinderbe-\ntreuung",
                    "Betreuungen",
                    "Ärzte",
                    "A\u0308rzte",
                    "Aerzte",
                    "Straße",
                    "Betrieb",
                    "Beiträge",
                    "Nord-See",
                    "Kindernord-Seeufer",
                    "See",
                    "ab",
                    "aber",
                    "Ein-\nund",
                    "un-\nd",
                    "1'111.00",
                    "1\u2009111",
                    "1 111",
                    "100.--",
                    "0,01",
                    "\uD801\uDC28bc\uD801\uDC28",
                    "a".repeat(100) + "-\nbe",
                    "\u4E2D\u6587",
                    "<b>",
                    "&");

    private static final List<String> SPACES = List.of(" ", "\n", ", ", "-", "", "\t");

    /** Each one is a single group, so any place means that Lucene finds the page. */
    private static final List<String> SEARCHES =
            List.of(
                    "Betreuung",
                    "Betreuungen",
                    "aerzte",
                    "erz",
                    "Beitrag",
                    "trieb",
                    "strasse",
                    "ass",
                    "Nord-See",
                    "ab",
                    "be",
                    "1'111",
                    "100",
                    "0.01",
                    "bc\uD801\uDC28",
                    "\u4E2D",
                    "\"See ab\"",
                    "\"Betrieb Straße\"");

    @Test
    void findsAPlaceOnExactlyThePagesOfLucene() throws IOException {
        List<String> pages = randomPages();
        try (TextAnalyzer analyzer = new TextAnalyzer();
                Directory memory = new ByteBuffersDirectory();
                IndexWriter writer = new IndexWriter(memory, new IndexWriterConfig(analyzer))) {
            for (int page = 0; page < pages.size(); page++) {
                writer.addDocument(entry(page, pages.get(page)));
            }
            try (DirectoryReader reader = DirectoryReader.open(writer)) {
                IndexSearcher searcher = new IndexSearcher(reader);
                for (String search : SEARCHES) {
                    Set<Integer> found = pagesOfLucene(searcher, analyzer, search);
                    assertTrue(!found.isEmpty() && found.size() < PAGES, "proves nothing");
                    assertEquals(found, pagesWithPlaces(pages, analyzer, search), search);
                }
            }
        }
    }

    private static Set<Integer> pagesOfLucene(
            IndexSearcher searcher, TextAnalyzer analyzer, String search) throws IOException {
        Set<Integer> found = new TreeSet<>();
        Query query = new SearchQueryBuilder(analyzer).build(search);
        for (ScoreDoc hit : searcher.search(query, PAGES).scoreDocs) {
            Document entry = searcher.storedFields().document(hit.doc);
            found.add(entry.getField("page").numericValue().intValue());
        }
        return found;
    }

    private static Set<Integer> pagesWithPlaces(
            List<String> pages, TextAnalyzer analyzer, String search) {
        HitFinder finder = new HitFinder(analyzer, search);
        Set<Integer> found = new TreeSet<>();
        for (int page = 0; page < pages.size(); page++) {
            List<TextSpan> places = finder.find(pages.get(page));
            checkPlaces(places, pages.get(page));
            if (!places.isEmpty()) {
                found.add(page);
            }
        }
        return found;
    }

    private static void checkPlaces(List<TextSpan> places, String text) {
        int next = 0;
        for (TextSpan place : places) {
            assertTrue(place.start() >= next, "places overlap");
            assertTrue(place.length() > 0, "an empty place");
            next = place.end();
        }
        assertTrue(next <= text.length(), "a place is outside the text");
    }

    private static List<String> randomPages() {
        Random random = new Random(1);
        List<String> pages = new ArrayList<>();
        for (int page = 0; page < PAGES; page++) {
            StringBuilder text = new StringBuilder();
            for (int i = random.nextInt(12); i >= 0; i--) {
                text.append(WORDS.get(random.nextInt(WORDS.size())));
                text.append(SPACES.get(random.nextInt(SPACES.size())));
            }
            pages.add(text.toString());
        }
        return pages;
    }

    private static Document entry(int page, String text) {
        Document entry = new Document();
        entry.add(new StoredField("page", page));
        for (IndexField field : IndexField.values()) {
            entry.add(new TextField(field.fieldName(), text, Field.Store.NO));
        }
        return entry;
    }
}
