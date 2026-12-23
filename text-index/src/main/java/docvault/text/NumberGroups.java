package docvault.text;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps the digit groups of one number together, because Lucene cuts words at a space.
 *
 * <p>A thin space is a group sign. A normal space can also stand between two numbers. Then the
 * groups become one word that is not a number, so neither reading gives a wrong entry.
 */
final class NumberGroups {

    private static final String NORMAL_SPACES = " \u00A0";
    private static final String THIN_SPACES = "\u2009\u202F";

    private static final Pattern GROUPS =
            Pattern.compile(
                    "(?<![\\p{L}\\p{N}.,'\u2019_])[1-9][0-9]{0,2}"
                            + "(?:["
                            + NORMAL_SPACES
                            + THIN_SPACES
                            + "][0-9]{3})++(?![\\p{L}\\p{N}])");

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
        return NORMAL_SPACES.indexOf(character) >= 0;
    }

    private static MappedText sameLength(StringBuilder text) {
        MappedText.Builder mapped = new MappedText.Builder(text.length());
        for (int i = 0; i < text.length(); i++) {
            mapped.append(text.charAt(i), i, i + 1);
        }
        return mapped.build(text.length());
    }
}
