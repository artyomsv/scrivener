package docvault.service.document;

import docvault.service.web.Texts;
import java.text.Normalizer;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Cleans the name of a file (docs/spec/05, section 3.3). A person did not type it for us, so it is
 * repaired and never refused.
 */
final class FileName {

    /**
     * Signs that nobody sees: control characters, line ends, halves of a character, and all signs
     * of the kind "format". Some of these change the direction of the text, and then a name shows
     * another ending than it has. The joiner U+200D goes too, so a joined picture becomes several.
     */
    private static final Pattern REMOVED = Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]");

    /** Also the fixed and the narrow space, which strip() leaves. */
    private static final Pattern SPACE = Pattern.compile("\\p{Zs}");

    /** Names of folders. They say nothing about the file. */
    private static final Set<String> FOLDERS = Set.of(".", "..");

    private FileName() {}

    /** The name to store. It is empty when nothing is left, and then the page says so. */
    static String clean(String sent) {
        String name = visible(sent);
        return FOLDERS.contains(name) ? "" : name;
    }

    private static String visible(String sent) {
        int folderEnd = Math.max(sent.lastIndexOf('/'), sent.lastIndexOf('\\'));
        String kept = REMOVED.matcher(sent.substring(folderEnd + 1)).replaceAll("");
        String name =
                SPACE.matcher(Normalizer.normalize(kept, Normalizer.Form.NFC))
                        .replaceAll(" ")
                        .strip();
        if (name.codePointCount(0, name.length()) <= Texts.LINE) {
            return name;
        }
        return name.substring(0, name.offsetByCodePoints(0, Texts.LINE)).strip();
    }

    /** The first name of a document (docs/spec/05, section 8.2). ".pdf" alone is no ending. */
    static String withoutEnding(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot).strip() : name;
    }
}
