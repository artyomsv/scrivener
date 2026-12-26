package docvault.pack.chzhtax.rules;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Two spellings of one bank or insurer: the same words in another order or form, more words, or an
 * abbreviation. The pack has no list of issuers, so two quite different names stay two issuers.
 */
final class IssuerName {

    private static final Set<String> LEGAL_FORMS = Set.of("ag", "sa", "gmbh", "sarl", "ltd");

    private static final Pattern NO_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");

    /**
     * The same legal forms with dots or spaces, at each place of a name. A longer row of single
     * letters is no legal form: it can be the initials of a person.
     */
    private static final Pattern DOTTED_FORM =
            Pattern.compile(
                    "(?<![\\p{L}\\p{N}])(?<!\\p{L}\\.\\p{Z}?)"
                            + "(?:s\\.?\\p{Z}?a\\.?\\p{Z}?r\\.\\p{Z}?l"
                            + "|g\\.\\p{Z}?m\\.\\p{Z}?b\\.\\p{Z}?h"
                            + "|s\\.\\p{Z}?a|a\\.\\p{Z}?g)"
                            + "(?![\\p{L}\\p{N}])(?!\\.\\p{Z}?\\p{L}(?:\\.|$))\\.?");

    /** Shorter words must be equal. So "paper 1" and "paper 10" are two names. */
    private static final int COMMON_START = 3;

    private static final int LONGEST_ABBREVIATION = 5;

    private IssuerName() {}

    /** A missing name can be each name. */
    static boolean canBeOne(String one, String other) {
        return canBeOne(words(one), words(other))
                || canBeOne(words(writtenOut(one)), words(writtenOut(other)));
    }

    private static boolean canBeOne(List<String> first, List<String> second) {
        String joined = String.join("", first);
        String otherJoined = String.join("", second);
        return joined.startsWith(otherJoined)
                || otherJoined.startsWith(joined)
                || holds(first, second)
                || holds(second, first)
                || isShortFor(first, otherJoined)
                || isShortFor(second, joined);
    }

    /**
     * The same for two spellings that differ only in their form, not in their words. It is in the
     * ID of a checklist item, so a change of it loses marks.
     */
    static String folded(String name) {
        return String.join("", words(writtenOut(name)));
    }

    /** "ue" for "ü". A written "ue" stays, so two different names never become one. */
    private static String writtenOut(String name) {
        return Normalizer.normalize(name, Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT)
                .replace("ä", "ae")
                .replace("ö", "oe")
                .replace("ü", "ue");
    }

    private static List<String> words(String name) {
        String plain =
                Normalizer.normalize(name, Normalizer.Form.NFD)
                        .replaceAll("\\p{M}", "")
                        .toLowerCase(Locale.ROOT);
        return NO_WORD.splitAsStream(DOTTED_FORM.matcher(plain).replaceAll(" "))
                .filter(word -> !word.isEmpty() && !LEGAL_FORMS.contains(word))
                .toList();
    }

    private static boolean holds(List<String> all, List<String> some) {
        return some.stream().allMatch(word -> all.stream().anyMatch(other -> isAlike(word, other)));
    }

    /** Also two forms of one word, for example the name of a town and its adjective. */
    private static boolean isAlike(String word, String other) {
        return word.equals(other)
                || (Math.min(word.length(), other.length()) >= COMMON_START
                        && word.regionMatches(0, other, 0, COMMON_START));
    }

    /** One short word whose letters stand in this order in the long name, from its first letter. */
    private static boolean isShortFor(List<String> name, String longName) {
        if (name.size() != 1 || name.getFirst().length() > LONGEST_ABBREVIATION) {
            return false;
        }
        String letters = name.getFirst();
        int found = 0;
        for (int place = 0; place < longName.length() && found < letters.length(); place++) {
            if (longName.charAt(place) == letters.charAt(found)) {
                found++;
            } else if (place == 0) {
                return false;
            }
        }
        return found == letters.length();
    }
}
