package docvault.text;

import java.text.Normalizer;

/**
 * Brings a page text and a quote into one form, so that they can be compared sign by sign (part 06,
 * section 12.4). There is no "almost equal".
 */
public final class QuoteNormaliser {

    /** Below this no character joins with the one before it. */
    private static final int FIRST_MARK = 0x0300;

    private QuoteNormaliser() {}

    /**
     * The result leads each place back to the given text. It is empty for a text of only spaces and
     * signs without shape. Each page contains an empty text, so the caller must refuse such a
     * quote.
     */
    public static MappedText normalise(String text) {
        MappedText visible = withoutShapeless(text);
        MappedText oneForm = visible.then(withOneForm(visible.text()));
        MappedText joined = oneForm.then(LineJoin.join(oneForm.text()));
        return joined.then(withOneSpace(joined.text()));
    }

    /** Step 2 runs first: a sign without shape can stand between a letter and its mark. */
    private static MappedText withoutShapeless(String text) {
        MappedText.Builder visible = new MappedText.Builder(text.length());
        int start = 0;
        while (start < text.length()) {
            int codePoint = text.codePointAt(start);
            int end = start + Character.charCount(codePoint);
            if (!Signs.isShapeless(codePoint)) {
                for (int i = start; i < end; i++) {
                    visible.append(text.charAt(i), i, i + 1);
                }
            }
            start = end;
        }
        return visible.build(text.length());
    }

    /** Steps 1 and 3. */
    private static MappedText withOneForm(String text) {
        MappedText.Builder oneForm = new MappedText.Builder(text.length() + 8);
        int start = 0;
        while (start < text.length()) {
            int end = endOfCharacter(text, start);
            String form = compatible(text.substring(start, end));
            for (int i = 0; i < form.length(); i++) {
                oneForm.append(oneSign(form.charAt(i)), start, end);
            }
            start = end;
        }
        return oneForm.build(text.length());
    }

    /** Takes all that Unicode joins with this character, so the pieces give the form of all. */
    private static int endOfCharacter(String text, int start) {
        int end = start + Character.charCount(text.codePointAt(start));
        while (end < text.length() && belongsToCharacter(text, start, end)) {
            end += Character.charCount(text.codePointAt(end));
        }
        return end;
    }

    private static boolean belongsToCharacter(String text, int start, int next) {
        int codePoint = text.codePointAt(next);
        if (codePoint < FIRST_MARK || isDigitOfAnotherForm(codePoint)) {
            return false;
        }
        String added = compatible(Character.toString(codePoint));
        if (Signs.isMark(added.codePointAt(0))) {
            return true;
        }
        String character = text.substring(start, next);
        return !compatible(character + added).equals(compatible(character) + added);
    }

    /**
     * NFKC of one character with its marks. A digit of another form stays as it is: "10" with a
     * raised 2 is not "102". No mark joins with such a digit, so the marks can stand alone.
     */
    private static String compatible(String character) {
        int first = character.codePointAt(0);
        if (!isDigitOfAnotherForm(first)) {
            return nfkc(character);
        }
        int length = Character.charCount(first);
        return character.substring(0, length) + nfkc(character.substring(length));
    }

    /** Raised, lowered or circled digits, fractions, and signs such as the square metre. */
    private static boolean isDigitOfAnotherForm(int codePoint) {
        return codePoint > 0x7F
                && !Character.isDigit(codePoint)
                && nfkc(Character.toString(codePoint)).codePoints().anyMatch(Character::isDigit);
    }

    private static String nfkc(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC);
    }

    /** Only the signs of the specification. All others must be equal in page and quote. */
    private static char oneSign(char sign) {
        return switch (sign) {
            case '\u2018', '\u2019' -> '\'';
            case '\u201C', '\u201D', '\u201E', '\u00AB', '\u00BB' -> '"';
            case '\u2013', '\u2014' -> '-';
            default -> sign;
        };
    }

    /** Steps 5 and 6. */
    private static MappedText withOneSpace(String text) {
        MappedText.Builder oneSpace = new MappedText.Builder(text.length());
        int start = 0;
        while (start < text.length()) {
            int end = start;
            while (end < text.length() && isSpace(text.charAt(end))) {
                end++;
            }
            if (end == start) {
                oneSpace.append(text.charAt(start), start, start + 1);
                start++;
            } else {
                if (start > 0 && end < text.length()) {
                    oneSpace.append(' ', start, end);
                }
                start = end;
            }
        }
        return oneSpace.build(text.length());
    }

    private static boolean isSpace(char sign) {
        return Character.isWhitespace(sign) || Character.isSpaceChar(sign);
    }
}
