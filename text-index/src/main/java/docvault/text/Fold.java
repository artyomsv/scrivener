package docvault.text;

import java.text.Normalizer;
import java.util.Locale;

/**
 * The fold of part 05, section 15.1. It looks at one character with its own marks and never at the
 * neighbours, so a part of a word is folded in the same way as the full word.
 */
public final class Fold {

    private static final int DIAERESIS = 0x0308;
    private static final int NO_BASE = -1;

    private Fold() {}

    public static MappedText fold(String text) {
        MappedText.Builder folded = new MappedText.Builder(text.length() + 8);
        int start = 0;
        while (start < text.length()) {
            int end = endOfCharacter(text, start);
            if (end == start + 1 && text.charAt(start) < 0x80) {
                folded.append(foldAscii(text.charAt(start)), start, end);
            } else {
                folded.append(foldCharacter(text.substring(start, end)), start, end);
            }
            start = end;
        }
        return folded.build(text.length());
    }

    private static int endOfCharacter(String text, int start) {
        int end = start + Character.charCount(text.codePointAt(start));
        while (end < text.length() && Signs.isMark(text.codePointAt(end))) {
            end += Character.charCount(text.codePointAt(end));
        }
        return end;
    }

    private static char foldAscii(char character) {
        return character == '`' ? '\'' : Character.toLowerCase(character);
    }

    private static String foldCharacter(String character) {
        int first = character.codePointAt(0);
        if (first == Signs.SOFT_HYPHEN) {
            return "";
        }
        // NFKC makes a space with a mark from the acute sign, so it is tested first.
        if (Signs.isApostrophe(first)) {
            return "'";
        }
        String lower =
                Normalizer.normalize(character, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return replaceMarksAndSigns(Normalizer.normalize(lower, Normalizer.Form.NFD));
    }

    private static String replaceMarksAndSigns(String decomposed) {
        StringBuilder folded = new StringBuilder();
        int base = NO_BASE;
        for (int codePoint : decomposed.codePoints().toArray()) {
            if (!Signs.isMark(codePoint)) {
                base = codePoint;
                appendBase(folded, codePoint);
            } else if (codePoint == DIAERESIS && (base == 'a' || base == 'o' || base == 'u')) {
                folded.append('e');
                base = NO_BASE;
            }
        }
        return folded.toString();
    }

    private static void appendBase(StringBuilder folded, int codePoint) {
        if (codePoint == 'ß') {
            folded.append("ss");
        } else if (Signs.isApostrophe(codePoint)) {
            folded.append('\'');
        } else if (Signs.isHyphen(codePoint)) {
            folded.append('-');
        } else {
            folded.appendCodePoint(codePoint);
        }
    }
}
