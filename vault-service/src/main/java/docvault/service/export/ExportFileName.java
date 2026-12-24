package docvault.service.export;

import java.util.Locale;
import java.util.regex.Pattern;

/** Names of the files in an export (part 05, section 18.3). They work on each system. */
final class ExportFileName {

    /** The whole name with its number. */
    static final int MAX_LENGTH = 100;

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
        return start + cut(clean(name), MAX_LENGTH - start.length());
    }

    private static String clean(String name) {
        String permitted = withoutBadEnd(FORBIDDEN.matcher(name).replaceAll("_"));
        if (permitted.isEmpty()) {
            return "file";
        }
        // Our number protects the name already. This helps a person who removes the number.
        return RESERVED.matcher(permitted).matches() ? "_" + permitted : permitted;
    }

    private static String cut(String name, int max) {
        if (name.length() <= max) {
            return name;
        }
        String ending = ENDING.matcher(name).results().map(r -> r.group()).findFirst().orElse("");
        int end = max - ending.length();
        // Two units can be one character. Half of it cannot be written as UTF-8.
        if (Character.isHighSurrogate(name.charAt(end - 1))) {
            end--;
        }
        return withoutBadEnd(name.substring(0, end) + ending);
    }

    private static String withoutBadEnd(String name) {
        return DOTS_OR_SPACES_AT_THE_END.matcher(name).replaceAll("");
    }
}
