package docvault.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Part 06, section 16.6. The texts are made up. */
class PassageSplitterTest {

    private static final int MAX = PassageSplitter.MAX_LENGTH;

    @Test
    void anEmptyPageHasNoPassage() {
        assertEquals(List.of(), PassageSplitter.split(1, ""));
    }

    @Test
    void aShortPageIsOnePassage() {
        assertEquals(
                List.of(new Passage(3, new TextSpan(0, 15))),
                PassageSplitter.split(3, "TEST ein Satz.\n"));
    }

    @Test
    void shortParagraphsStayTogether() {
        assertEquals(
                List.of("TEST eins.\n\nTEST zwei.\n\nTEST drei."),
                texts("TEST eins.\n\nTEST zwei.\n\nTEST drei."));
    }

    @Test
    void aHeadingStartsAPassage() {
        assertEquals(
                List.of("Titel\n\nArt. 1 Abzug\n\nTEST eins.\n\n", "§ 2 Frist\n\nTEST zwei."),
                texts("Titel\n\nArt. 1 Abzug\n\nTEST eins.\n\n§ 2 Frist\n\nTEST zwei."));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "TEST zwei.",
                "TEST zwei:",
                "- TEST zwei",
                "12",
                "0.01\tTEST",
                "TEST zwei\nTEST drei",
                "TEST Kinderbe-"
            })
    void anotherBlockIsNoHeading(String block) {
        assertEquals(1, texts("TEST eins.\n\n" + block + "\n\nTEST vier.").size());
    }

    @Test
    void aLongLineIsNoHeading() {
        assertEquals(2, texts("TEST eins.\n\n" + "a".repeat(120)).size());
        assertEquals(1, texts("TEST eins.\n\n" + "a".repeat(121)).size());
    }

    @Test
    void aParagraphThatDoesNotFitStartsAPassage() {
        String first = "a".repeat(700) + ".\n\n";
        String second = "b".repeat(700) + ".";

        assertEquals(List.of(first, second), texts(first + second));
    }

    @Test
    void theLimitIsReachedAndNotCrossed() {
        String full = "a".repeat(MAX - 1) + ".";

        assertEquals(List.of(full), texts(full));
        assertEquals(List.of("a".repeat(MAX), "."), texts("a" + full));
    }

    @Test
    void aHeadingStaysWithItsLongParagraph() {
        String heading = "Art. 1 Abzug\n\n";
        List<String> passages = texts(heading + "Der Abzug ist TEST. ".repeat(60));

        assertEquals(2, passages.size());
        assertTrue(passages.getFirst().startsWith(heading + "Der Abzug"));
    }

    @Test
    void aLongParagraphIsCutAfterASentence() {
        String sentence = "Am 1. Januar gilt\nTEST als Satz. ";
        for (String passage : texts(sentence.repeat(100))) {
            assertTrue(passage.startsWith("Am 1."), "not the start of a sentence");
            assertTrue(passage.endsWith("Satz. "), "not the end of a sentence");
        }
    }

    @Test
    void aLongTableIsCutAfterARow() {
        String row = "TEST-1 Nr. Abzug\tCHF 0.01\n";
        List<String> passages = texts(row.repeat(200));

        assertEquals(5, passages.size());
        for (String passage : passages) {
            assertEquals(0, passage.length() % row.length(), "a row is cut");
        }
    }

    @Test
    void aTextWithoutSentencesIsCutAtALineAndThenAtAWord() {
        assertTrue(texts("ab cd\n".repeat(300)).getFirst().endsWith("cd\n"));
        assertTrue(texts("abc ".repeat(400)).getFirst().endsWith("abc "));
    }

    @Test
    void aCharacterIsNeverCutInHalf() {
        List<String> pairs = texts("a" + "\uD835\uDC00".repeat(1000));
        assertEquals(MAX - 1, pairs.getFirst().length());
        List<String> marks = texts("a" + "e\u0301".repeat(1000));
        assertEquals(MAX - 1, marks.getFirst().length());
    }

    /** The parts are the hard ones: headings, tables, spaces, marks and long words. */
    @Test
    void allPassagesTogetherAreThePage() {
        String[] parts = {
            "Titel\n\n",
            "\n",
            "\n\n",
            " ",
            "\t",
            "TEST Satz. ",
            "0.01\t0.01\n",
            "a".repeat(1300),
            "\uD835\uDC00".repeat(700),
            "\u0301".repeat(1300),
            " ".repeat(1300),
            "\r\n\r\n",
            "ab "
        };
        Random random = new Random(1);
        for (int round = 0; round < 500; round++) {
            StringBuilder text = new StringBuilder();
            for (int i = random.nextInt(60); i > 0; i--) {
                text.append(parts[random.nextInt(parts.length)]);
            }
            checkPage(text.toString());
        }
    }

    @Test
    void aPageCountsFromOne() {
        assertThrows(IllegalArgumentException.class, () -> PassageSplitter.split(0, "TEST"));
    }

    /** If this test fails, passages have other places: raise VERSION, then this list. */
    @Test
    void theVersionNamesExactlyTheseRules() {
        String text =
                "Titel\n\nTEST eins.\n\nArt. 2\n\n"
                        + "TEST Satz eins. ".repeat(100)
                        + "\n\n0.01\tTEST\n\nEnde";
        assertEquals(1, PassageSplitter.VERSION);
        assertEquals(
                List.of(
                        new TextSpan(0, 19),
                        new TextSpan(19, 1192),
                        new TextSpan(1211, 429),
                        new TextSpan(1640, 4)),
                PassageSplitter.split(1, text).stream().map(Passage::place).toList());
    }

    private static void checkPage(String text) {
        List<Passage> passages = PassageSplitter.split(7, text);
        int next = 0;
        for (Passage passage : passages) {
            assertEquals(7, passage.page());
            assertEquals(next, passage.place().start());
            assertTrue(passage.place().length() > 0, "an empty passage");
            assertTrue(passage.place().length() <= MAX, "a passage is too long");
            next = passage.place().end();
        }
        assertEquals(text.length(), next);
        assertEquals(passages, PassageSplitter.split(7, text));
    }

    private static List<String> texts(String text) {
        return PassageSplitter.split(1, text).stream()
                .map(passage -> text.substring(passage.place().start(), passage.place().end()))
                .toList();
    }
}
