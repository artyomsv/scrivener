package docvault.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.analysis.tokenattributes.OffsetAttribute;
import org.apache.lucene.analysis.tokenattributes.PositionIncrementAttribute;
import org.apache.lucene.util.Version;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The chains of part 05, section 15.3. */
class TextAnalyzerTest {

    /** One entry of a chain, with the original text at its place. */
    private record Entry(String term, int position, String original) {}

    @Test
    void wordFoldsAndKeepsStopWords() throws IOException {
        assertEquals(
                List.of("die", "aerzte", "und", "die", "strasse"),
                terms(IndexField.WORD, "Die Ärzte und die Straße"));
    }

    @Test
    void wordJoinsALineEndAndLeadsBack() throws IOException {
        assertEquals(
                List.of(
                        new Entry("die", 0, "Die"),
                        new Entry("kinderbetreuung", 1, "Kinderbe-\ntreuung"),
                        new Entry("ein", 2, "Ein"),
                        new Entry("und", 3, "und"),
                        new Entry("aerzte", 4, "Ärzte")),
                entries(IndexField.WORD, "Die Kinderbe-\ntreuung, Ein-\nund Ärzte"));
    }

    @Test
    void aWordHasAtMost100Characters() throws IOException {
        assertEquals(List.of("a".repeat(100)), terms(IndexField.WORD, "a".repeat(100)));
        assertEquals(List.of("a".repeat(100), "a"), terms(IndexField.WORD, "a".repeat(101)));
    }

    @ParameterizedTest
    @CsvSource({
        "Beiträge, Beitrag",
        "Betreuungen, Betreuung",
        "Ärzte, Arzte",
        "Aerzte, Ärzte",
        "STRASSE, Straße"
    })
    void stemIsEqualForFormsOfAWord(String one, String other) throws IOException {
        assertEquals(terms(IndexField.STEM, one), terms(IndexField.STEM, other));
    }

    @Test
    void stemIsNotEqualForOtherWords() throws IOException {
        assertEquals(
                List.of("beitrag", "betreuung"), terms(IndexField.STEM, "Beiträge Betreuungen"));
    }

    @Test
    void partLeavesAGapBetweenWords() throws IOException {
        assertEquals(
                List.of(
                        new Entry("aer", 1, "Ärzt"),
                        new Entry("erz", 2, "Ärzt"),
                        new Entry("rzt", 3, "Ärzt"),
                        new Entry("abc", 5, "abc"),
                        new Entry("def", 7, "def")),
                entries(IndexField.PART, "Ärzt abc xy def z"));
    }

    @Test
    void partNeverCutsACharacterInHalf() throws IOException {
        String letter = "\uD801\uDC28";
        assertEquals(
                List.of("a" + letter + "b", letter + "bc"),
                terms(IndexField.PART, "a" + letter + "bc"));
    }

    @Test
    void numberKeepsOnlyNumbers() throws IOException {
        assertEquals(
                List.of(
                        new Entry("0.01", 2, "0,01"),
                        new Entry("1111", 4, "1'111.00"),
                        new Entry("7", 5, "7")),
                entries(IndexField.NUMBER, "TEST CHF 0,01 oder 1'111.00 (7) 01.01.1970 ab"));
    }

    @Test
    void commaAndPointGiveTheSameNumber() throws IOException {
        assertEquals(List.of("0.01"), terms(IndexField.NUMBER, "0,01"));
        assertEquals(List.of("0.01"), terms(IndexField.NUMBER, "0.01"));
    }

    @ParameterizedTest
    @CsvSource({
        "100, 100",
        "100.00, 100",
        "100.0, 100",
        "100.--, 100",
        "100.-, 100",
        "0.00, 0",
        "1000, 1000",
        "100.50, 100.50",
        "100.05, 100.05"
    })
    void decimalsThatAreOnlyZerosAreLeftOut(String text, String number) throws IOException {
        assertEquals(List.of(number), terms(IndexField.NUMBER, text));
    }

    @Test
    void nameAndIssuerHaveTheSameChains() throws IOException {
        try (TextAnalyzer analyzer = new TextAnalyzer()) {
            assertEquals("[aerzte]", read(analyzer, "name_word", "Ärzte").toString());
            assertEquals("[arzt]", read(analyzer, "issuer_stem", "Ärzte").toString());
            assertEquals("[aer, erz, rzt]", read(analyzer, "name_part", "Ärzt").toString());
            assertEquals("[7]", read(analyzer, "issuer_number", "Ärzte 7").toString());
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "1.234",
                "1,234",
                "1 111",
                "1 111.00",
                "1\u00A0111,00",
                "11 111 111",
                "TEST 1 111, a",
                "Fr.1 111.00",
                "CHF1 111.00",
                "1 111CHF",
                "1 111.00CHF",
                "1\u2007111.00",
                "1\u2009111 111"
            })
    void aNumberWithTwoReadingsGivesNoEntry(String text) throws IOException {
        assertEquals(List.of(), terms(IndexField.NUMBER, text));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "1\u2009111.00",
                "1\u202F111.00",
                "1'111.00",
                "1\u2019111,00",
                "1\u00B4111.00",
                "1`111.00",
                "1\u2032111.00"
            })
    void digitGroupsAreOneNumber(String text) throws IOException {
        assertEquals(List.of(new Entry("1111", 0, text)), entries(IndexField.NUMBER, text));
    }

    @ParameterizedTest
    @CsvSource({
        "1970 111, 1970 111",
        "5 11, 5 11",
        "0.01 111, 0.01 111",
        "5\t111, 5 111",
        "'5\n111', 5 111",
        "5 1111, 5 1111",
        "10.50 111, 10.50 111",
        "1\u2019111 222, 1111 222",
        "5 111 2222, 2222"
    })
    void numbersSideBySideStayApart(String text, String numbers) throws IOException {
        assertEquals(List.of(numbers.split(" ", -1)), terms(IndexField.NUMBER, text));
    }

    @Test
    void emptyTextGivesNothing() throws IOException {
        for (IndexField field : IndexField.values()) {
            assertEquals(List.of(), terms(field, ""));
            assertEquals(List.of(), terms(field, " -\n.\t"));
        }
    }

    @Test
    void oneAnalyzerServesAllFieldsAgain() throws IOException {
        try (TextAnalyzer analyzer = new TextAnalyzer()) {
            for (int round = 0; round < 2; round++) {
                assertEquals("[aerzte]", read(analyzer, "word", "Ärzte").toString());
                assertEquals("[aer, erz, rzt]", read(analyzer, "part", "Ärzt").toString());
                assertEquals("[]", read(analyzer, "number", "Ärzte").toString());
            }
        }
    }

    @Test
    void anUnknownFieldIsRefused() {
        try (TextAnalyzer analyzer = new TextAnalyzer()) {
            assertThrows(
                    IllegalArgumentException.class, () -> analyzer.tokenStream("other", "TEST"));
        }
    }

    /** If this test fails, a stored index is out of date: raise INDEX_VERSION, then this list. */
    @Test
    void theIndexVersionNamesExactlyTheseRules() throws IOException {
        String text = "Ärzte 1'111.00";
        assertEquals(
                List.of(
                        2,
                        10,
                        List.of("aerzte", "1'111.00"),
                        List.of("arzt", "1'111.00"),
                        List.of(
                                "aer", "erz", "rzt", "zte", "1'1", "'11", "111", "11.", "1.0",
                                ".00"),
                        List.of("1111")),
                List.of(
                        TextAnalyzer.INDEX_VERSION,
                        Version.LATEST.major,
                        terms(IndexField.WORD, text),
                        terms(IndexField.STEM, text),
                        terms(IndexField.PART, text),
                        terms(IndexField.NUMBER, text)));
    }

    private static List<String> terms(IndexField field, String text) throws IOException {
        return entries(field, text).stream().map(Entry::term).toList();
    }

    private static List<Entry> entries(IndexField field, String text) throws IOException {
        List<Entry> entries = new ArrayList<>();
        try (TextAnalyzer analyzer = new TextAnalyzer();
                TokenStream stream = analyzer.tokenStream(field.fieldName(), text)) {
            CharTermAttribute term = stream.addAttribute(CharTermAttribute.class);
            OffsetAttribute place = stream.addAttribute(OffsetAttribute.class);
            PositionIncrementAttribute step = stream.addAttribute(PositionIncrementAttribute.class);
            int position = -1;
            stream.reset();
            while (stream.incrementToken()) {
                position += step.getPositionIncrement();
                String original = text.substring(place.startOffset(), place.endOffset());
                entries.add(new Entry(term.toString(), position, original));
            }
            stream.end();
            assertEquals(text.length(), place.endOffset());
        }
        return entries;
    }

    private static List<String> read(Analyzer analyzer, String field, String text)
            throws IOException {
        List<String> terms = new ArrayList<>();
        try (TokenStream stream = analyzer.tokenStream(field, text)) {
            CharTermAttribute term = stream.addAttribute(CharTermAttribute.class);
            stream.reset();
            while (stream.incrementToken()) {
                terms.add(term.toString());
            }
            stream.end();
        }
        return terms;
    }
}
