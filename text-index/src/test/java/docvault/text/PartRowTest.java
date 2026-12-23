package docvault.text;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.PhraseQuery;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;

/** Asks a real index for a row of pieces, as the search does. */
class PartRowTest {

    @ParameterizedTest
    @CsvSource({
        "Betreuung, Kinderbetreuungskosten, true",
        "reuung, 'Kinderbe-\ntreuungskosten', true",
        "aerzt, Kinderärzte, true",
        "Straße, Hauptstrasse, true",
        "abcdef, abcdef, true",
        "abcdef, abc def, false",
        "abcdef, abc xy def, false",
        "abcdef, abc-def, false",
        "abcdef, 'abc\ndef', false",
        "abcd, abc bcd, false",
        "bcde, abcd cdex, false",
        "Betreuung, Betreu ung, false"
    })
    void matchesOnlyInsideOneWord(String part, String text, boolean found) throws IOException {
        try (TextAnalyzer analyzer = new TextAnalyzer();
                Directory memory = new ByteBuffersDirectory()) {
            try (IndexWriter writer = new IndexWriter(memory, new IndexWriterConfig(analyzer))) {
                Document page = new Document();
                page.add(new TextField(IndexField.PART.fieldName(), text, Field.Store.NO));
                writer.addDocument(page);
            }
            try (DirectoryReader reader = DirectoryReader.open(memory)) {
                int hits = new IndexSearcher(reader).count(row(analyzer, part));
                assertEquals(found ? 1 : 0, hits);
            }
        }
    }

    private static PhraseQuery row(TextAnalyzer analyzer, String part) throws IOException {
        PhraseQuery.Builder row = new PhraseQuery.Builder();
        String field = IndexField.PART.fieldName();
        try (TokenStream pieces = analyzer.tokenStream(field, part)) {
            CharTermAttribute piece = pieces.addAttribute(CharTermAttribute.class);
            pieces.reset();
            while (pieces.incrementToken()) {
                row.add(new Term(field, piece.toString()));
            }
            pieces.end();
        }
        return row.build();
    }
}
