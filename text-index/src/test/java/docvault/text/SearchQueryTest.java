package docvault.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.IOException;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-SRC-01: asks a real index. The texts are made up. */
@Covers({"FR-40", "FR-42"})
class SearchQueryTest {

    private final TextAnalyzer analyzer = new TextAnalyzer();
    private final Directory memory = new ByteBuffersDirectory();
    private IndexWriter writer;

    @BeforeEach
    void open() throws IOException {
        writer = new IndexWriter(memory, new IndexWriterConfig(analyzer));
    }

    @AfterEach
    void close() throws IOException {
        writer.close();
        memory.close();
        analyzer.close();
    }

    /** Part 05, section 15.4, one row after the other, and then what must not be found. */
    @ParameterizedTest
    @CsvSource({
        "Betreuung, Kinderbetreuungskosten, true",
        "Betreuungen, Kinderbetreuungskosten, true",
        "aerzte, Ärzte, true",
        "Ärzte, Aerzte, true",
        "Beitrag, Beiträge, true",
        "strasse, Straße, true",
        "trieb, Betrieb, true",
        "Betreuung, 'Kinderbetreu-\nungskosten', true",
        "0.01, '0,01', true",
        "100, 100.00, true",
        "100.--, 100, true",
        "ab, ab, true",
        "ab, aber, false",
        "Betreuung, Betreu ung, false",
        "Beitrag, Betrag, false",
        "trieb, Treib, false",
        "0.01, 0.02, false",
        "100, 101.00, false"
    })
    void findsTheRowsOfTheTable(String search, String text, boolean found) throws IOException {
        addPage(text);

        assertEquals(found ? 1 : 0, count(search));
    }

    @ParameterizedTest
    @CsvSource({
        // OCR lost the two dots
        "Ärzte, Arzte, true",
        // a mark after its letter, as some computers write it
        "A\u0308rzte, Ärzte, true",
        "Kin\u00ADder, Kinder, true",
        "a, a, true",
        "a, ab, false",
        "öl, Köln, false",
        "10, 10.00, true",
        "10, 100, false",
        "1'111, 1\u2009111.00, true",
        "1\u2009111.00, 1'111.--, true",
        "1\u2009111.00, 1 xx 111.00, false",
        "a-100, 100.00, false",
        "Nord-See, Nord-See, true",
        "Nord-See, See Nord, false",
        "E-Mail, E-Mails, true",
        "zh-see, See, false"
    })
    void findsWholeWordsAndNumbers(String search, String text, boolean found) throws IOException {
        addPage(text);

        assertEquals(found ? 1 : 0, count(search));
    }

    @ParameterizedTest
    @CsvSource({
        "TEST Betrag, true",
        "Betrag TEST, true",
        "TEST fehlt, false",
        "'\"TEST Betrag\"', true",
        "'\"Betrag TEST\"', false",
        "'\"TEST Betrags\"', false",
        "'\"EST Betrag\"', false",
        "'\u201ETEST Betrag\u201C', true",
        "'\u201EBetrag TEST\u201C', false",
        "'\u00ABBetrag TEST\u00BB', false",
        "'0.01 \"CHF 0.01\" Betrag', true",
        "'0.02 \"CHF 0.01\" Betrag', false",
        "'\"Betrag TEST', true",
        "'TEST \"\" Betrag', true",
        "TEST & Betrag, true"
    })
    void allWordsAndPhrasesMustMatch(String search, boolean found) throws IOException {
        addPage("TEST Betrag CHF 0.01");

        assertEquals(found ? 1 : 0, count(search));
    }

    @Test
    void allWordsMustMatchOnTheSamePage() throws IOException {
        addPage("TEST eins");
        addPage("TEST zwei");

        assertEquals(2, count("TEST"));
        assertEquals(0, count("eins zwei"));
    }

    @ParameterizedTest
    @CsvSource({
        "Betrag OR fehlt, false",
        "Betrag || fehlt, false",
        "Betrag -TEST, true",
        "+Betrag, true",
        "Betr*, true",
        "B*g, false",
        "Betrug~, false",
        "word:Betrag, false",
        "[a TO z], false",
        "*:*, true",
        "(Betrag, true",
        "Betrag^2, false",
        "\\Betrag, true"
    })
    void signsOfLuceneAreNormalText(String search, boolean found) throws IOException {
        addPage("TEST Betrag CHF 0.01");

        assertEquals(found ? 1 : 0, count("TEST " + search));
    }

    @Test
    void aDocumentMatchesOnNameAndIssuerTogether() throws IOException {
        Document document = new Document();
        add(document, IndexText.NAME, "TEST-Ausweis Kinderbetreuung");
        add(document, IndexText.ISSUER, "TEST-Kasse 7");
        writer.addDocument(document);

        assertEquals(1, count("Betreuung kasse"));
        assertEquals(1, count("\"TEST Kasse\""));
        assertEquals(0, count("\"Kinderbetreuung TEST\""));
        assertEquals(0, count("Betreuung fehlt"));
    }

    @Test
    void theNameCountsDouble() throws IOException {
        addPage("Betrag");
        Document document = new Document();
        add(document, IndexText.NAME, "Betrag");
        writer.addDocument(document);

        ScoreDoc[] hits = search("Betrag");

        assertEquals(2, hits.length);
        assertEquals(1, hits[0].doc);
        assertEquals(2 * hits[1].score, hits[0].score, 0.0001f);
    }

    @Test
    void theSameWordIsBeforeAnotherFormAndAPart() throws IOException {
        addPage("Kinderbeiträge");
        addPage("Beiträge");
        addPage("Beitrag");

        ScoreDoc[] hits = search("Beiträge");

        assertEquals(3, hits.length);
        assertEquals(1, hits[0].doc);
        assertEquals(2, hits[1].doc);
        assertEquals(0, hits[2].doc);
    }

    /** Both pages have words and pieces of the same number, so only the weights decide. */
    @Test
    void theSameLongWordIsBeforeItsParts() throws IOException {
        addPage("Kinderbetreuungskosten Test");
        addPage("Kinderbetreuung Testzeichen");
        for (int i = 0; i < 10; i++) {
            addPage("Testzeichen Kapitelnamen");
        }

        ScoreDoc[] hits = search("Kinderbetreuung");

        assertEquals(2, hits.length);
        assertEquals(1, hits[0].doc);
        assertTrue(hits[0].score > hits[1].score, "the parts score as much as the word");
    }

    @Test
    void theLargestTextCanBeAsked() throws IOException {
        String text = "a-Kinderbetreuung".repeat(12).substring(0, 190) + " 1 2 3 4 5";
        addPage(text);

        assertTrue(text.length() <= SearchQueryBuilder.MAX_LENGTH);
        assertEquals(1, count(text));
    }

    private void addPage(String text) throws IOException {
        Document page = new Document();
        add(page, IndexText.PAGE, text);
        writer.addDocument(page);
    }

    private static void add(Document entry, IndexText kind, String text) {
        for (IndexField field : IndexField.values()) {
            entry.add(new TextField(kind.fieldName(field), text, Field.Store.NO));
        }
    }

    private int count(String text) throws IOException {
        return search(text).length;
    }

    private ScoreDoc[] search(String text) throws IOException {
        try (DirectoryReader reader = DirectoryReader.open(writer)) {
            IndexSearcher searcher = new IndexSearcher(reader);
            return searcher.search(new SearchQueryBuilder(analyzer).build(text), 10).scoreDocs;
        }
    }
}
