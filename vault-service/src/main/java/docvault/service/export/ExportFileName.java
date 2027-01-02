package docvault.service.export;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

/** Names of the files in an export (part 05, section 18.3). They work on each system. */
final class ExportFileName {

    /** The whole name with its number. */
    static final int MAX_LENGTH = 100;

    /** The same in UTF-8. Most file systems of Linux take no longer name. */
    static final int MAX_BYTES = 255;

    /** Path signs, signs that Windows refuses, and signs that nobody sees, for example U+202E. */
    private static final Pattern FORBIDDEN =
            Pattern.compile("[/\\\\:*?\"<>|\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]");

    private static final Pattern DOTS_OR_SPACES_AT_THE_END = Pattern.compile("[. ]+$");

    /** Windows keeps these names for devices, also with an ending and with spaces before it. */
    private static final Pattern RESERVED =
            Pattern.compile(
                    "(?i)(?:CON|PRN|AUX|NUL|CONIN\\$|CONOUT\\$"
                            + "|(?:COM|LPT)[1-9\u00B9\u00B2\u00B3]) *(?:\\..*)?");

    /** An ending that stays when the name is cut. */
    private static final Pattern ENDING = Pattern.compile("(?<=.)\\.[^. ]{1,10}$");

    private ExportFileName() {}

    /** For example "00001_TEST-letter.pdf". The number makes the name unique in the export. */
    static String of(int number, String name) {
        if (number < 1) {
            throw new IllegalArgumentException("The first number is 1, not " + number);
        }
        String start = String.format(Locale.ROOT, "%05d_", number);
        return start + cut(clean(name), start.length());
    }

    /** The place of an original in the ZIP. The table of the documents names it in the same way. */
    static String pathOf(int number, String name) {
        return "originals/" + of(number, name);
    }

    private static String clean(String name) {
        String permitted = withoutBadEnd(FORBIDDEN.matcher(name).replaceAll("_"));
        if (permitted.isEmpty()) {
            return "file";
        }
        // Our number protects the name already. This helps a person who removes the number.
        return RESERVED.matcher(permitted).matches() ? "_" + permitted : permitted;
    }

    /**
     * @param taken the length of the number. It has only signs of one byte
     */
    private static String cut(String name, int taken) {
        if (fits(name, taken)) {
            return name;
        }
        String ending = ENDING.matcher(name).results().map(r -> r.group()).findFirst().orElse("");
        int end = name.length() - ending.length();
        // Two units can be one character. Half of it cannot be written as UTF-8.
        while (!fits(name.substring(0, end) + ending, taken)
                || Character.isHighSurrogate(name.charAt(end - 1))) {
            end--;
        }
        return withoutBadEnd(name.substring(0, end) + ending);
    }

    private static boolean fits(String name, int taken) {
        return name.length() <= MAX_LENGTH - taken
                && name.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES - taken;
    }

    private static String withoutBadEnd(String name) {
        return DOTS_OR_SPACES_AT_THE_END.matcher(name).replaceAll("");
    }
}
