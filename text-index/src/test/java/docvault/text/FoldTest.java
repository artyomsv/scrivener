package docvault.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Locale;

/** The table of part 05, section 15.1, and the way back to the original text. */
class FoldTest {

    private static final String MIXED =
            "TEST Ärzte, Straße U\u0308ber caf\u00E9 cafe\u0301 d\u2019accord 0\u20110 \uFB03 "
                    + "\uD835\uDC00x \uD83D\uDE00 Kin\u00ADder \u01DE \u0149 \u00B4 \u00A8 \u2033";

    @ParameterizedTest
    @CsvSource({
        // Step 1: NFKC, then lower case.
        "TEST, test",
        "\uFB03, ffi",
        "\uFF21\uFF22, ab",
        "\uD835\uDC00, a",
        "\u0130, i",
        // Step 2: umlauts and sharp s, also as a letter with a mark.
        "Ärzte, aerzte",
        "Öl, oel",
        "Über, ueber",
        "Straße, strasse",
        "STRA\u1E9EE, strasse",
        "A\u0308rzte, aerzte",
        "U\u0308ber, ueber",
        "\u01DE, ae",
        // Step 3: other marks.
        "caf\u00E9, cafe",
        "cafe\u0301, cafe",
        "\u00E0, a",
        "na\u00EFf, naif",
        "a\u0301\u0327, a",
        "\u1EA5, a",
    })
    void foldsLetters(String original, String folded) {
        assertEquals(folded, Fold.fold(original).text());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "'", "`", "\u00B4", "\u2018", "\u2019", "\u201A", "\u201B", "\u2032", "\u02BC",
                "\u02BB", "\uFF07"
            })
    void allApostrophesAreOne(String apostrophe) {
        assertEquals("d'a", Fold.fold("d" + apostrophe + "a").text());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "-", "\u2010", "\u2011", "\u2012", "\u2013", "\u2014", "\u2015", "\u2212", "\u2043",
                "\uFE58", "\uFE63", "\uFF0D"
            })
    void allHyphensAreOne(String hyphen) {
        assertEquals("a-b", Fold.fold("a" + hyphen + "b").text());
    }

    @Test
    void softHyphenGoesAway() {
        MappedText folded = Fold.fold("Kin\u00ADder");

        assertEquals("kinder", folded.text());
        assertEquals(new TextSpan(0, 7), folded.original(0, 6));
        assertEquals(new TextSpan(4, 3), folded.original(3, 6));
    }

    @ParameterizedTest
    @CsvSource({
        // original, start and end in the folded text, start and length in the original text
        "xÄy, 0, 1, 0, 1",
        "xÄy, 1, 3, 1, 1",
        "xÄy, 1, 2, 1, 1",
        "xÄy, 2, 3, 1, 1",
        "xÄy, 3, 4, 2, 1",
        "xßy, 1, 3, 1, 1",
        "xßy, 3, 4, 2, 1",
        "xU\u0308y, 1, 3, 1, 2",
        "xU\u0308y, 3, 4, 3, 1",
        "xe\u0301\u0327y, 1, 2, 1, 3",
        "xe\u0301\u0327y, 2, 3, 4, 1",
        "x\uD835\uDC00y, 1, 2, 1, 2",
        "x\uD835\uDC00y, 2, 3, 3, 1",
        "x\uD83D\uDE00y, 1, 3, 1, 2",
        "x\uD83D\uDE00y, 1, 2, 1, 2",
        "x\uD83D\uDE00y, 3, 4, 3, 1",
        "d\u2019a, 1, 2, 1, 1",
        "a\u2013b, 2, 3, 2, 1",
        "x\uFB03y, 2, 3, 1, 1",
    })
    void leadsBackToTheOriginal(String original, int start, int end, int place, int length) {
        assertEquals(new TextSpan(place, length), Fold.fold(original).original(start, end));
    }

    @Test
    void everyPieceLeadsToItsOwnCharacters() {
        MappedText folded = Fold.fold(MIXED);
        int length = folded.text().length();
        for (int start = 0; start < length; start++) {
            for (int end = start + 1; end <= length; end++) {
                TextSpan span = folded.original(start, end);
                String again = Fold.fold(MIXED.substring(span.start(), span.end())).text();
                assertTrue(again.contains(folded.text().substring(start, end)), start + "-" + end);
                assertTrue(again.length() <= end - start + 4, start + "-" + end + " is too wide");
            }
        }
    }

    @Test
    void aWordPartIsFoldedLikeTheFullWord() {
        String whole = Fold.fold(MIXED).text();
        for (int cut = 1; cut < MIXED.length(); cut++) {
            boolean insideCharacter =
                    Character.isLowSurrogate(MIXED.charAt(cut))
                            || Signs.isMark(MIXED.codePointAt(cut));
            if (!insideCharacter) {
                String left = Fold.fold(MIXED.substring(0, cut)).text();
                assertEquals(whole, left + Fold.fold(MIXED.substring(cut)).text());
            }
        }
    }

    @Test
    void aFoldedTextStaysTheSame() {
        for (int codePoint = 0; codePoint <= Character.MAX_CODE_POINT; codePoint++) {
            String folded = Fold.fold(Character.toString(codePoint)).text();
            assertEquals(folded, Fold.fold(folded).text(), Integer.toHexString(codePoint));
        }
    }

    @Test
    void emptyTextIsPossible() {
        MappedText folded = Fold.fold("");

        assertEquals("", folded.text());
        assertEquals(new TextSpan(0, 0), folded.original(0, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> folded.original(0, 1));
    }

    @Test
    void textOfOnlyMarksOrHalfAPairDoesNotStop() {
        assertEquals("", Fold.fold("\u0308\u0301").text());
        assertEquals("\uD83D", Fold.fold("\uD83D").text());
        assertEquals("a\uDE00", Fold.fold("a\uDE00").text());
    }

    @Test
    void aLongTextLeadsBackAtItsEnd() {
        String original = "Äß ".repeat(50_000) + "TEST";
        MappedText folded = Fold.fold(original);

        assertEquals(5 * 50_000 + 4, folded.text().length());
        assertEquals(
                new TextSpan(3 * 50_000, 4), folded.original(5 * 50_000, folded.text().length()));
    }

    @Test
    void theTextIsNotInTheDescription() {
        assertFalse(Fold.fold("CANARY-1").toString().toLowerCase(Locale.ROOT).contains("canary"));
    }
}
