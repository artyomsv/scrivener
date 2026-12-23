package docvault.text;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps the digit groups of one number together, because Lucene cuts words at a space and at some
 * kinds of apostrophe.
 *
 * <p>An apostrophe and a thin space are group signs. Another space can also stand between two
 * numbers. Then the groups become one word that is not a number, so neither reading gives a wrong
 * entry. Letters at the start or end do not matter: {@code CHF1 111} has the same two readings.
 */
final class NumberGroups {

    private static final String THIN_SPACES = "\u2009\u202F";

    private static final Pattern GROUPS =
            Pattern.compile(
                    "(?<!\\p{N})(?<!\\p{N}[.,"
                            + Signs.APOSTROPHES
                            + "])[1-9][0-9]{0,2}(?:(?:["
                            + Signs.APOSTROPHES
                            + "][0-9]{3}(?!\\p{N}))++|(?:\\p{Zs}[0-9]{3}(?!\\p{N}))++)");

    private NumberGroups() {}

    static MappedText connect(String text) {
        StringBuilder connected = new StringBuilder(text);
        Matcher groups = GROUPS.matcher(text);
        while (groups.find()) {
            char sign = groups.group().chars().anyMatch(NumberGroups::isNormalSpace) ? '_' : '\'';
            for (int i = groups.start(); i < groups.end(); i++) {
                if (!Character.isDigit(text.charAt(i))) {
                    connected.setCharAt(i, sign);
                }
            }
        }
        return sameLength(connected);
    }

    private static boolean isNormalSpace(int character) {
        return Character.isSpaceChar(character) && THIN_SPACES.indexOf(character) < 0;
    }

    private static MappedText sameLength(StringBuilder text) {
        MappedText.Builder mapped = new MappedText.Builder(text.length());
        for (int i = 0; i < text.length(); i++) {
            mapped.append(text.charAt(i), i, i + 1);
        }
        return mapped.build(text.length());
    }
}
