package docvault.text;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Cuts the text of a person into words and phrases (part 05, section 16.1). */
final class SearchText {

    /** Phones and word processors write other double quotes than the keyboard of a computer. */
    private static final String QUOTES = "\"\u201C\u201D\u201E\u201F\u00AB\u00BB\uFF02";

    private static final Pattern PHRASE =
            Pattern.compile("[" + QUOTES + "]([^" + QUOTES + "]*+)[" + QUOTES + "]");

    /** A thin space between two digits is a group sign, so it does not end a word. */
    private static final Pattern BETWEEN_WORDS =
            Pattern.compile(
                    "(?:[\\s\\p{Z}"
                            + QUOTES
                            + "&&[^\u2009\u202F]]"
                            + "|(?<![0-9])[\u2009\u202F]|[\u2009\u202F](?![0-9]))++");

    /** One word, or the text between two quotes. */
    // holds content
    record Part(String text, boolean phrase) {

        /** Never the text: it is the question of a person. */
        @Override
        public String toString() {
            return "Part[" + text.length() + " characters]";
        }
    }

    private SearchText() {}

    /** The form of a page text (part 05, section 6.4): NFC and no soft hyphens. */
    static String pageForm(String typed) {
        String visible = typed.replace(String.valueOf(Signs.SOFT_HYPHEN), "");
        return Normalizer.normalize(visible, Normalizer.Form.NFC).strip();
    }

    static List<Part> cut(String text) {
        List<Part> parts = new ArrayList<>();
        Matcher phrase = PHRASE.matcher(text);
        int next = 0;
        while (phrase.find()) {
            addWords(text.substring(next, phrase.start()), parts);
            parts.add(new Part(phrase.group(1), true));
            next = phrase.end();
        }
        addWords(text.substring(next), parts);
        return parts;
    }

    static List<String> words(String text) {
        return BETWEEN_WORDS.splitAsStream(text).filter(word -> !word.isEmpty()).toList();
    }

    /** A thin space between two digits, as in {@link #BETWEEN_WORDS}. */
    static boolean isGroupSign(String text, int place) {
        return (text.charAt(place) == '\u2009' || text.charAt(place) == '\u202F')
                && place > 0
                && place + 1 < text.length()
                && isDigit(text.charAt(place - 1))
                && isDigit(text.charAt(place + 1));
    }

    private static boolean isDigit(char sign) {
        return sign >= '0' && sign <= '9';
    }

    private static void addWords(String text, List<Part> parts) {
        for (String word : words(text)) {
            parts.add(new Part(word, false));
        }
    }
}
