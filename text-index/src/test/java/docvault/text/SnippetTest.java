package docvault.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Part 05, section 16.2. The texts are made up. */
class SnippetTest {

    private static final int MAX = Snippet.MAX_LENGTH;

    private final TextAnalyzer analyzer = new TextAnalyzer();

    @AfterEach
    void close() {
        analyzer.close();
    }

    @Test
    void aShortTextIsKeptWithoutTheSpacesAround() {
        Snippet snippet = snippet("Betrag", " \nTEST Betrag\nCHF 0.01\n");

        assertEquals("TEST [Betrag]\nCHF 0.01", show(snippet));
    }

    @Test
    void theHitIsInTheMiddleOfALongText() {
        String shown =
                show(snippet("Betrag", "Wort ".repeat(100) + "Betrag" + " Wort".repeat(100)));

        assertEquals("Wort ".repeat(19) + "[Betrag]" + " Wort".repeat(19), shown);
    }

    @Test
    void aHitAtTheStartOrEndLeavesTheRoomToTheOtherSide() {
        assertEquals(
                "[Betrag]" + " Wort".repeat(38),
                show(snippet("Betrag", "Betrag" + " Wort".repeat(100))));
        assertEquals(
                "Wort ".repeat(38) + "[Betrag]",
                show(snippet("Betrag", "Wort ".repeat(100) + "Betrag")));
    }

    @Test
    void allHitsInTheSnippetAreMarked() {
        String text = "Wort ".repeat(100) + "TEST eins TEST zwei " + "Wort ".repeat(100) + "TEST";
        Snippet snippet = snippet("TEST", text);

        assertEquals(2, snippet.places().size());
        assertTrue(show(snippet).contains("Wort [TEST] eins [TEST] zwei Wort"));
    }

    /** The word before and after the cut is a joined word or a number with a thin space. */
    @ParameterizedTest
    @ValueSource(strings = {"Kinderbe-\ntreuung", "1\u2009111.00", "Straße"})
    void noWordIsCutAtAnyPlace(String word) {
        for (int length = 1; length <= 40; length++) {
            String filler = "x".repeat(length);
            String around = (word + " ").repeat(40);
            Snippet snippet = snippet("TEST", around + filler + " TEST " + filler + " " + around);

            assertTrue(snippet.text().length() <= MAX, "too long");
            assertTrue(snippet.text().length() > MAX - 2 * word.length() - 2, "too short");
            for (String piece : snippet.text().split(" ", -1)) {
                assertTrue(List.of(word, filler, "TEST").contains(piece), "a word is cut");
            }
        }
    }

    @Test
    void theFullWordAroundAPartIsShown() {
        String text = "Wort ".repeat(100) + "Kinderbetreu-\nungskosten " + "Wort ".repeat(100);

        assertTrue(
                show(snippet("Betreuung", text)).contains("Wort Kinder[betreu-\nung]skosten Wort"));
    }

    @Test
    void aRowOfSignsWithoutASpaceIsCutAtTheLimit() {
        String text = "x/".repeat(150) + "Betrag" + "/x".repeat(150);
        Snippet snippet = snippet("Betrag", text);

        assertEquals(MAX, snippet.text().length());
        assertTrue(show(snippet).contains("x/[Betrag]/x"));
    }

    @Test
    void aCharacterIsNeverCutInHalf() {
        String sign = "\uD83D\uDE00";
        for (String after : List.of("", "/")) {
            String text = sign.repeat(200) + "Betrag" + after + sign.repeat(200);
            String shown = show(snippet("Betrag", text));

            assertTrue(shown.length() <= MAX + 2, "too long");
            assertFalse(Character.isLowSurrogate(shown.charAt(0)));
            assertFalse(Character.isHighSurrogate(shown.charAt(shown.length() - 1)));
            assertTrue(shown.contains("[Betrag]"));
        }
    }

    /** Each line end inside the word adds two characters, so the word is longer than a snippet. */
    @Test
    void aHitThatIsLongerThanASnippetIsCut() {
        String text = "a-\n".repeat(99) + "a";
        Snippet snippet = snippet("a".repeat(100), text);

        assertEquals(MAX, snippet.text().length());
        assertEquals(List.of(new TextSpan(0, MAX)), snippet.places());
    }

    @Test
    void aSnippetNeedsAPlace() {
        assertThrows(IllegalArgumentException.class, () -> HitFinder.snippet("TEST", List.of()));
    }

    @Test
    void aSnippetDoesNotShowItsText() {
        assertEquals("Snippet[8 characters, 1 places]", snippet("CANARY", "CANARY-1").toString());
    }

    private Snippet snippet(String search, String text) {
        return HitFinder.snippet(text, new HitFinder(analyzer, search).find(text));
    }

    private static String show(Snippet snippet) {
        return Marks.show(snippet.text(), snippet.places());
    }
}
