package docvault.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.text.SearchTextRefused.Reason;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-SRC-01: the places of the hits, shown here with [ and ]. The texts are made up. */
class HitFinderTest {

    private final TextAnalyzer analyzer = new TextAnalyzer();

    @AfterEach
    void close() {
        analyzer.close();
    }

    /** Part 05, section 15.4, one row after the other. */
    @ParameterizedTest
    @CsvSource({
        "Betreuung, Kinderbetreuungskosten, Kinder[betreuung]skosten",
        "Betreuungen, Kinderbetreuungskosten, Kinder[betreuung]skosten",
        "aerzte, Ärzte, [Ärzte]",
        "Ärzte, Aerzte, [Aerzte]",
        "Beitrag, Beiträge, [Beiträge]",
        "strasse, Straße, [Straße]",
        "trieb, Betrieb, Be[trieb]",
        "Betreuung, 'Kinderbetreu-\nungskosten', 'Kinder[betreu-\nung]skosten'",
        "0.01, 'CHF 0,01', 'CHF [0,01]'",
        "100, CHF 100.00, CHF [100.00]",
        "100, CHF 100.--, CHF [100].--",
        "ab, ab, [ab]",
        "ab, aber, aber"
    })
    void marksTheRowsOfTheTable(String search, String text, String marked) {
        assertEquals(marked, find(search, text));
    }

    /** Each change of a length stands before a hit, so a wrong map moves the hit. */
    @Test
    void placesAreRightAfterUmlautsAndAJoinedLineEnd() {
        String text = "Größe für Ärzte: Kinderbe-\ntreuung,\nEin-\nund Ausgang, Straße 7";

        assertEquals(
                "Größe für [Ärzte]: Kinder[be-\ntreuung],\nEin-\nund Ausgang, [Straße] 7",
                find("strasse betreuung aerzte", text));
        assertEquals(
                List.of(new TextSpan(10, 5), new TextSpan(23, 11), new TextSpan(54, 6)),
                new HitFinder(analyzer, "strasse betreuung aerzte").find(text));
    }

    @ParameterizedTest
    @CsvSource({
        // one character of the paper gives two folded ones
        "erz, Ärzte, [Ärz]te",
        "rzt, Ärzte, Ä[rzt]e",
        "ass, Straße, Str[aß]e",
        // a mark after its letter
        "erz, A\u0308rzte, [A\u0308rz]te",
        "ärzte, A\u0308rzte, [A\u0308rzte]",
        // a character of two UTF-16 units
        "bcd, \uD801\uDC28bcde, \uD801\uDC28[bcd]e",
        "test, testtest, [test][test]",
        "aaa, baaaa, b[aaaa]"
    })
    void marksOnlyThePart(String search, String text, String marked) {
        assertEquals(marked, find(search, text));
    }

    @ParameterizedTest
    @CsvSource({
        "Nord-See, Die Nord-See, Die [Nord]-[See]",
        "Nord-See, See Nord, See Nord",
        "Nord-See, Kindernord-Seeufer, Kinder[nord]-[See]ufer",
        "'\"TEST Betrag\"', 'TEST Betrag, Betrag TEST', '[TEST] [Betrag], Betrag TEST'",
        "'\"EST Betrag\"', TEST Betrag, TEST Betrag",
        "1'111, 'CHF 1\u2009111.00', 'CHF [1\u2009111.00]'",
        "1'111, CHF 1 111.00, CHF 1 111.00"
    })
    void marksEachWordOfARow(String search, String text, String marked) {
        assertEquals(marked, find(search, text));
    }

    @Test
    void overlappingPlacesAreJoined() {
        assertEquals("[Kinderbetreuung]", find("kinderbe betreuung", "Kinderbetreuung"));
        assertEquals("[Kinder][betreuung]", find("kinder betreuung", "Kinderbetreuung"));
    }

    /** A document entry can match with one word in the name and one in the issuer. */
    @Test
    void aWordThatIsMissingDoesNotMatter() {
        assertEquals("TEST-[Ausweis]", find("Ausweis Kasse", "TEST-Ausweis"));
        assertEquals(List.of(), new HitFinder(analyzer, "Kasse").find("TEST-Ausweis"));
        assertEquals(List.of(), new HitFinder(analyzer, "Kasse").find(""));
    }

    @Test
    void theFirst50PlacesAreKept() {
        HitFinder finder = new HitFinder(analyzer, "TEST");

        assertEquals(50, finder.find("TEST ".repeat(50)).size());
        List<TextSpan> places = finder.find("TEST ".repeat(51));
        assertEquals(50, places.size());
        assertEquals(new TextSpan(0, 4), places.getFirst());
        assertEquals(new TextSpan(245, 4), places.getLast());
    }

    /** The answer is numbers and plain text. Nothing is added and nothing is replaced. */
    @Test
    void signsOfHtmlStayAsTheyAre() {
        String text = "<b>TEST</b> & \"Betrag\" <script>";
        List<TextSpan> places = new HitFinder(analyzer, "test betrag").find(text);
        Snippet snippet = HitFinder.snippet(text, places);

        assertEquals(List.of(new TextSpan(3, 4), new TextSpan(15, 6)), places);
        assertEquals(new Snippet(text, places), snippet);
    }

    @Test
    void aTextWithoutAWordIsRefusedAsInTheQuery() {
        SearchTextRefused refusal =
                assertThrows(SearchTextRefused.class, () -> new HitFinder(analyzer, "&"));

        assertEquals(Reason.REQUIRED, refusal.reason());
    }

    private String find(String search, String text) {
        return Marks.show(text, new HitFinder(analyzer, search).find(text));
    }
}
