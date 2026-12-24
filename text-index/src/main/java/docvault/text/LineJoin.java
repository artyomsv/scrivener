package docvault.text;

import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Joins a word that was cut at a line end (part 05, section 15.2). */
public final class LineJoin {

    /** After a letter: hyphen, line end, and then a word that starts with a small letter. */
    private static final Pattern CUT =
            Pattern.compile("(?<=\\p{L}\\p{M}{0,4})[-\u2010]\r?\n(?=(\\p{Ll}[\\p{L}\\p{M}]*+))");

    /** "Ein- und Ausgang" is not one word. */
    private static final Set<String> OWN_WORDS = Set.of("und", "oder", "bzw");

    private LineJoin() {}

    public static MappedText join(String text) {
        MappedText.Builder joined = new MappedText.Builder(text.length());
        Matcher cut = CUT.matcher(text);
        int copied = 0;
        while (cut.find()) {
            if (!OWN_WORDS.contains(cut.group(1))) {
                copy(text, copied, cut.start(), joined);
                copied = cut.end();
            }
        }
        copy(text, copied, text.length(), joined);
        return joined.build(text.length());
    }

    private static void copy(String text, int start, int end, MappedText.Builder joined) {
        for (int i = start; i < end; i++) {
            joined.append(text.charAt(i), i, i + 1);
        }
    }
}
