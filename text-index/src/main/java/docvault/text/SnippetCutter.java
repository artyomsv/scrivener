package docvault.text;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/** Cuts a snippet at word ends. A word that was cut at a line end stays one word. */
final class SnippetCutter {

    private static final int MAX = Snippet.MAX_LENGTH;

    private final String text;

    /** The places of all spaces between two words. */
    private final BitSet spaces;

    private SnippetCutter(String text) {
        this.text = text;
        this.spaces = spacesBetweenWords(text);
    }

    static Snippet cut(String text, List<TextSpan> places) {
        if (places.isEmpty()) {
            throw new IllegalArgumentException("a snippet needs a place");
        }
        TextSpan window = new SnippetCutter(text).around(places.getFirst());
        List<TextSpan> inside = new ArrayList<>();
        for (TextSpan place : places) {
            int start = Math.max(place.start(), window.start());
            int end = Math.min(place.end(), window.end());
            if (start < end) {
                inside.add(new TextSpan(start - window.start(), end - start));
            }
        }
        return new Snippet(text.substring(window.start(), window.end()), inside);
    }

    /** The line end inside a joined word is not in the joined text, so it is no space here. */
    private static BitSet spacesBetweenWords(String text) {
        BitSet spaces = new BitSet(text.length());
        MappedText joined = LineJoin.join(text);
        for (int i = 0; i < joined.text().length(); i++) {
            char sign = joined.text().charAt(i);
            if ((Character.isWhitespace(sign) || Character.isSpaceChar(sign))
                    && !SearchText.isGroupSign(joined.text(), i)) {
                spaces.set(joined.originalStart(i));
            }
        }
        return spaces;
    }

    private TextSpan around(TextSpan place) {
        int wordStart = spaces.previousSetBit(place.start() - 1) + 1;
        int wordEnd = spaceOrEnd(place.end());
        int room = MAX - (wordEnd - wordStart);
        if (room < 0) {
            return insideLongWord(place, wordStart, wordEnd);
        }
        int end = Math.min(text.length(), Math.max(0, wordStart - room / 2) + MAX);
        int start = Math.max(0, end - MAX);
        if (start > 0 && !spaces.get(start - 1)) {
            start = spaceOrEnd(start);
        }
        if (end < text.length() && !spaces.get(end)) {
            end = spaces.previousSetBit(end);
        }
        start = spaces.nextClearBit(start);
        end = spaces.previousClearBit(end - 1) + 1;
        return new TextSpan(start, end - start);
    }

    /** A row of signs without a space can be longer than a snippet. */
    private TextSpan insideLongWord(TextSpan place, int wordStart, int wordEnd) {
        int before = Math.max(0, MAX - place.length()) / 2;
        int start = Math.max(wordStart, place.start() - before);
        while (start < place.start() && !Signs.startsCharacter(text, start)) {
            start++;
        }
        int limit = Math.min(wordEnd, start + MAX);
        int end = limit;
        while (end > place.start() && !Signs.startsCharacter(text, end)) {
            end--;
        }
        // One character with more marks than a snippet has room for.
        return new TextSpan(start, (end > place.start() ? end : limit) - start);
    }

    private int spaceOrEnd(int from) {
        int space = spaces.nextSetBit(from);
        return space < 0 ? text.length() : space;
    }
}
