package docvault.text;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cuts the pages of an official source into passages (part 06, section 16.6). The passages of a
 * page have no gap and no overlap, so together they are the text of the page.
 */
public final class PassageSplitter {

    /** Raise it with each change that can cut a text at another place. It is in the bundle. */
    public static final int VERSION = 1;

    /** Counted in UTF-16 units, as the places in a page text. */
    public static final int MAX_LENGTH = 1200;

    /** A passage that must be cut inside a paragraph has at least this length. */
    private static final int MIN_CUT = MAX_LENGTH / 2;

    private static final int NO_PLACE = -1;

    private static final Pattern BLOCK_END = Pattern.compile("\n[ \t\r]*+\n\\s*+");

    /** One short line with a letter, no tab and no sign of a sentence at its end. */
    private static final Pattern HEADING =
            Pattern.compile("(?=.*\\p{L})[\\p{L}\\p{N}§][^\n\t]{0,118}[^\\s.,;:!?-]");

    private final int page;
    private final String text;
    private final List<Passage> passages = new ArrayList<>();
    private int start;

    /** The open passage has more than headings, so the next heading starts a new one. */
    private boolean hasBody;

    private PassageSplitter(int page, String text) {
        this.page = page;
        this.text = text;
    }

    /** An empty page has no passage. */
    public static List<Passage> split(int page, String text) {
        PassageSplitter splitter = new PassageSplitter(page, text);
        Matcher blockEnd = BLOCK_END.matcher(text);
        int block = 0;
        while (blockEnd.find()) {
            splitter.addBlock(block, blockEnd.end());
            block = blockEnd.end();
        }
        splitter.addBlock(block, text.length());
        splitter.closeAt(text.length());
        return List.copyOf(splitter.passages);
    }

    private void addBlock(int block, int end) {
        String content = text.substring(block, end).strip();
        boolean heading = HEADING.matcher(content).matches();
        if (hasBody && (heading || end - start > MAX_LENGTH)) {
            closeAt(block);
        }
        while (end - start > MAX_LENGTH) {
            closeAt(lastGoodPlace());
        }
        hasBody |= !heading && !content.isEmpty();
    }

    private void closeAt(int end) {
        if (end > start) {
            passages.add(new Passage(page, new TextSpan(start, end - start)));
        }
        start = end;
        hasBody = false;
    }

    /** In a table a line is one row, so there the end of a sentence does not count. */
    private int lastGoodPlace() {
        boolean table = text.substring(start, start + MAX_LENGTH).indexOf('\t') >= 0;
        int place = table ? NO_PLACE : lastPlace(this::startsSentence);
        if (place == NO_PLACE) {
            place = lastPlace(this::startsLine);
        }
        if (place == NO_PLACE) {
            place = lastPlace(this::startsWord);
        }
        if (place == NO_PLACE) {
            place = lastPlace(this::startsCharacter);
        }
        return place == NO_PLACE ? start + MAX_LENGTH : place;
    }

    private int lastPlace(IntPredicate isGood) {
        for (int place = start + MAX_LENGTH; place >= start + MIN_CUT; place--) {
            if (isGood.test(place)) {
                return place;
            }
        }
        return NO_PLACE;
    }

    /** A digit before the point is mostly a date or a number: {@code 1. Januar}. */
    private boolean startsSentence(int place) {
        if (!startsWord(place) || !Character.isUpperCase(text.codePointAt(place))) {
            return false;
        }
        int end = startOfSpace(place);
        return end >= start + 2
                && ".!?".indexOf(text.charAt(end - 1)) >= 0
                && !Character.isDigit(text.charAt(end - 2));
    }

    private boolean startsLine(int place) {
        return startsWord(place) && text.substring(startOfSpace(place), place).indexOf('\n') >= 0;
    }

    private boolean startsWord(int place) {
        return Character.isWhitespace(text.charAt(place - 1))
                && !Character.isWhitespace(text.charAt(place));
    }

    private boolean startsCharacter(int place) {
        return !Character.isLowSurrogate(text.charAt(place))
                && !Signs.isMark(text.codePointAt(place));
    }

    private int startOfSpace(int place) {
        int space = place;
        while (space > start && Character.isWhitespace(text.charAt(space - 1))) {
            space--;
        }
        return space;
    }
}
