package docvault.text;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LineJoinTest {

    @Test
    void joinsAWordAndLeadsBack() {
        MappedText joined = LineJoin.join("TEST Kinderbe-\ntreuung ja");

        assertEquals("TEST Kinderbetreuung ja", joined.text());
        assertEquals(new TextSpan(5, 17), joined.original(5, 20));
        assertEquals(new TextSpan(5, 8), joined.original(5, 13));
        assertEquals(new TextSpan(15, 7), joined.original(13, 20));
        assertEquals(new TextSpan(23, 2), joined.original(21, 23));
    }

    @Test
    void joinsAWordOverThreeLines() {
        MappedText joined = LineJoin.join("Kin-\nderbe-\r\ntreuung");

        assertEquals("Kinderbetreuung", joined.text());
        assertEquals(new TextSpan(0, 20), joined.original(0, 15));
        assertEquals(new TextSpan(5, 5), joined.original(3, 8));
    }

    @Test
    void joinsAfterAndBeforeAMark() {
        assertEquals("cafe\u0301bar", LineJoin.join("cafe\u0301-\nbar").text());
        assertEquals("Ku\u0308che", LineJoin.join("K\u2010\nu\u0308che").text());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "Ein-\nund Ausgang",
                "Ein-\noder Ausgang",
                "Ein-\nbzw. Ausgang",
                "Nord-\nSee",
                "0-\nab",
                "ab-\n0",
                "ab -\nab",
                "ab- \nab",
                "ab-ab",
                "ab\nab",
                "ab-\n\nab",
                "ab-\n",
                "-\nab"
            })
    void keepsAllOtherLineEnds(String text) {
        assertEquals(text, LineJoin.join(text).text());
    }

    @Test
    void anExceptionIsAFullWord() {
        assertEquals("abundant", LineJoin.join("ab-\nundant").text());
        assertEquals("abodern", LineJoin.join("ab-\nodern").text());
    }

    @Test
    void foldAndJoinLeadBackTogether() {
        String original = "xx Ärzte-\nhäuser";
        MappedText joined = LineJoin.join(original);
        MappedText folded = Fold.fold(joined.text());
        int start = folded.text().indexOf("haeuser");

        TextSpan inJoined = folded.original(start, start + 7);
        TextSpan inOriginal = joined.original(inJoined.start(), inJoined.end());

        assertEquals("häuser", original.substring(inOriginal.start(), inOriginal.end()));
    }
}
