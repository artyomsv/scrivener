package docvault.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.text.Normalizer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Part 06, section 12.4. The texts are made up. */
class QuoteNormaliserTest {

    private static final String PAGE =
            "  TEST Ärzte sagen: \u201EDer Abzug für Kinderbe-\ntreuung \u2013 max. "
                    + "CHF\u00A00.01 \u2013\ngilt\u201C.\n\n"
                    + "Die Ein-\nund Aus\u00ADgaben, d\u2019accord, u\u0308ber \uFB01x. ";

    @ParameterizedTest
    @CsvSource(
            quoteCharacter = '~',
            value = {
                // Step 1
                "\uFB01x, fix",
                "u\u0308ber, über",
                "\uFF11\uD835\uDFD0, 12",
                "10\u00B2, 10\u00B2",
                "\u00B2u\u0308, \u00B2ü",
                // Step 2
                "Aus\u00ADgaben, Ausgaben",
                "a\u200Bb\uFEFFc\u200Dd, abcd",
                "u\u200B\u0308ber, über",
                "a\uFE0Fb, ab",
                // Step 3
                "d\u2019a \u2018b\u2018, d'a 'b'",
                "\u201Ea\u201C \u201Da\u201D \u00ABa\u00BB, \"a\" \"a\" \"a\"",
                "a \u2013 b \u2014 c, a - b - c",
                // Step 4
                "~Kinderbe-\ntreuung~, Kinderbetreuung",
                "~Kinderbe\u2011\r\ntreuung~, Kinderbetreuung",
                "~Ein-\nund Ausgang~, Ein- und Ausgang",
                "~Nord-\nSee~, Nord- See",
                "~a \u2013\nb~, a - b",
                // Step 5
                "~a \t\n\n\u00A0\u2009b~, a b",
                // Step 6
                "~ \n a b\u00A0\n~, a b"
            })
    void bringsATextIntoOneForm(String text, String normalForm) {
        assertEquals(normalForm, normalForm(text));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "a\u201Ab",
                "a`b",
                "a\u2032b",
                "a\u2212b",
                "a\u2010b",
                "a\u2039b",
                "a\u2026b",
                "aAb",
                "a.b",
                "a,b",
                "aßb"
            })
    void allOtherSignsStayDifferent(String text) {
        String form = normalForm(text);
        for (String other : new String[] {"a'b", "a\"b", "a-b", "ab", "aab", "assb", "a b"}) {
            assertFalse(form.equals(other), text);
        }
    }

    /** Raised, lowered, circled, with brackets or a point, fractions, square metre, month. */
    @ParameterizedTest
    @CsvSource({
        "10\u00B2, 102",
        "10\u2070, 100",
        "10\u2082, 102",
        "10\u2461, 102",
        "1\u246B, 112",
        "10\u2475, 10(2)",
        "10\u2489, 102.",
        "1\uD83C\uDD00, 10.",
        "10\u00BD, 101\u20442",
        "10\u215F, 101\u2044",
        "10 \u33A1, 10 m2",
        "1\u32C0, 11\u6708"
    })
    void aDigitOfAnotherFormStaysDifferent(String text, String withNormalDigit) {
        assertEquals(text, normalForm(text));
        assertFalse(normalForm(text).contains(normalForm(withNormalDigit)));
        assertFalse(normalForm(withNormalDigit).contains(normalForm(text)));
    }

    @Test
    void onlyANormalDigitGivesANormalDigit() {
        for (int codePoint = 0; codePoint <= Character.MAX_CODE_POINT; codePoint++) {
            if (!Character.isDigit(codePoint)) {
                String form = normalForm("a" + Character.toString(codePoint) + "\u0308");
                assertFalse(
                        form.codePoints().anyMatch(Character::isDigit),
                        Integer.toHexString(codePoint));
            }
        }
    }

    @Test
    void aKeptDigitLeadsBackToItsPlace() {
        MappedText page = QuoteNormaliser.normalise("TEST \u00AD10\u00BD\u0308 \uFB01x\u00B2.");

        assertEquals("TEST 10\u00BD\u0308 fix\u00B2.", page.text());
        assertEquals(new TextSpan(8, 2), page.original(7, 9));
        assertEquals(new TextSpan(13, 1), page.original(13, 14));
    }

    @ParameterizedTest
    @CsvSource(
            quoteCharacter = '~',
            value = {
                "\"Der Abzug für Kinderbetreuung - max. CHF 0.01 - gilt\", "
                        + "~\u201EDer Abzug für Kinderbe-\ntreuung \u2013 max. "
                        + "CHF\u00A00.01 \u2013\ngilt\u201C~",
                "\u00ABDer Abzug, \u201EDer Abzug",
                "~Kinderbetreuung\n\u2014  max.~, ~Kinderbe-\ntreuung \u2013 max.~",
                "Ein- und Ausgaben, ~Ein-\nund Aus\u00ADgaben~",
                "~Ausga-\nben~, Aus\u00ADgaben",
                "~d'accord, über~, ~d\u2019accord, u\u0308ber~",
                "A\u0308rzte, Ärzte",
                "fix., \uFB01x.",
                "TEST, TEST"
            })
    void findsAQuoteAndItsPlace(String quote, String original) {
        MappedText page = QuoteNormaliser.normalise(PAGE);
        String form = normalForm(quote);
        int start = page.text().indexOf(form);

        assertTrue(start >= 0, "the quote is not found");
        TextSpan place = page.original(start, start + form.length());
        assertEquals(original, PAGE.substring(place.start(), place.end()));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Der Abzug für Kinderbetreuumg",
                "der Abzug",
                "CHF 0.02",
                "CHF 0,01",
                "CHF 0.01 gilt",
                "Arzte",
                "Aerzte",
                "Einund Ausgaben",
                "Kinderbe- treuung",
                "Der Abzug ... max."
            })
    void aChangedQuoteIsNotFound(String quote) {
        assertFalse(normalForm(PAGE).contains(normalForm(quote)));
    }

    @Test
    void theSecondRunChangesNothing() {
        assertSecondRunIsEqual(PAGE);
        assertSecondRunIsEqual("Ein-\nun-\nd a-\nb-\nc \u00B4a \u00B4\u0301");
        assertSecondRunIsEqual("\uFF76\uFF9E a\uFF9E\u0308 \u1100\u1161");
        for (int codePoint = 0; codePoint <= Character.MAX_CODE_POINT; codePoint++) {
            if (Character.isDefined(codePoint)) {
                String sign = Character.toString(codePoint);
                assertSecondRunIsEqual(sign);
                assertSecondRunIsEqual("a" + sign + "\u0308-\n" + sign + "b " + sign);
            }
        }
    }

    /** The pieces of step 1 give the same form as the whole text. */
    @Test
    void theFormIsThatOfUnicode() {
        for (int codePoint = 0xA0; codePoint <= Character.MAX_CODE_POINT; codePoint++) {
            String text = "a" + Character.toString(codePoint) + "\u0308\u0301\u0327b";
            String expected = Normalizer.normalize(text, Normalizer.Form.NFKC);
            if (Character.isLetter(codePoint)) {
                assertEquals(expected, normalForm(text), Integer.toHexString(codePoint));
            }
        }
    }

    @Test
    void emptyTextIsPossible() {
        assertEquals("", normalForm(""));
        assertEquals("", normalForm(" \n\u00AD\t"));
    }

    @Test
    void controlSignsGoAway() {
        assertEquals("ab c", normalForm("a" + (char) 0 + "b\tc" + (char) 7));
    }

    @Test
    void aLongTextLeadsBackAtItsEnd() {
        String text = "TEST \u2013\nÄrzte-\nhaus  ".repeat(10_000) + "Ende";
        MappedText page = QuoteNormaliser.normalise(text);
        int length = page.text().length();

        assertEquals(new TextSpan(text.length() - 4, 4), page.original(length - 4, length));
    }

    @Test
    void onlyChangesOfTheSameTextFitTogether() {
        MappedText other = Fold.fold("ab");

        assertThrows(IllegalArgumentException.class, () -> Fold.fold("abc").then(other));
    }

    private static void assertSecondRunIsEqual(String text) {
        String once = normalForm(text);
        assertEquals(once, normalForm(once), () -> Integer.toHexString(text.codePointAt(0)));
    }

    private static String normalForm(String text) {
        return QuoteNormaliser.normalise(text).text();
    }
}
