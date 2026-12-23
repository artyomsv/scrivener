package docvault.text;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads a number as it is printed on a paper (part 05, section 9.2). */
public final class NumberReader {

    /**
     * Groups have one kind of sign. The end can be {@code .--} or {@code .-} instead of decimals. A
     * minus is before or after the number.
     */
    private static final Pattern NUMBER =
            Pattern.compile(
                    "(?<before>-)? ?"
                            + "(?<whole>0|[1-9][0-9]{0,2}(?:(?:'[0-9]{3})++|(?: [0-9]{3})++)"
                            + "|[1-9][0-9]*+)"
                            + "(?:[.,](?:(?<decimals>[0-9]++)|(?<none>--?)))?"
                            + "(?: ?(?<after>-))?");

    private static final int GROUP_LENGTH = 3;

    private NumberReader() {}

    /**
     * The decimal text with {@code .} and without group signs. Empty, if this is not a number or if
     * it can be read in two ways, as {@code 1.234}.
     */
    public static Optional<String> read(String printed) {
        Matcher number = NUMBER.matcher(withOneKindOfSign(printed).strip());
        if (!number.matches() || hasTwoEnds(number) || canBeGroupOrDecimals(number)) {
            return Optional.empty();
        }
        String whole = number.group("whole").replace("'", "").replace(" ", "");
        String decimals = number.group("none") == null ? number.group("decimals") : "00";
        String amount = decimals == null ? whole : whole + "." + decimals;
        boolean minus = number.group("before") != null || number.group("after") != null;
        return Optional.of(minus && !isZero(amount) ? "-" + amount : amount);
    }

    private static boolean hasTwoEnds(Matcher number) {
        boolean after = number.group("after") != null;
        return after && (number.group("before") != null || number.group("none") != null);
    }

    private static boolean canBeGroupOrDecimals(Matcher number) {
        String whole = number.group("whole");
        String decimals = number.group("decimals");
        return decimals != null
                && decimals.length() == GROUP_LENGTH
                && whole.length() <= GROUP_LENGTH
                && !whole.equals("0");
    }

    private static boolean isZero(String amount) {
        return amount.chars().allMatch(character -> character == '0' || character == '.');
    }

    private static String withOneKindOfSign(String printed) {
        StringBuilder same = new StringBuilder(printed.length());
        for (int i = 0; i < printed.length(); i++) {
            char sign = printed.charAt(i);
            if (Signs.isApostrophe(sign)) {
                same.append('\'');
            } else if (Signs.isHyphen(sign)) {
                same.append('-');
            } else {
                same.append(Character.isSpaceChar(sign) ? ' ' : sign);
            }
        }
        return same.toString();
    }
}
