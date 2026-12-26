package docvault.service.document;

import docvault.service.web.Texts;
import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * Cleans the name of a file (docs/spec/05, section 3.3). A person did not type it for us, so it is
 * repaired and never refused.
 */
final class FileName {

    /**
     * Control characters, line ends, halves of a character, and the marks that change the direction
     * of the text: with them a name can show another ending than it has.
     */
    private static final Pattern REMOVED =
            Pattern.compile(
                    "[\\p{Cc}\\p{Cs}\\p{Zl}\\p{Zp}\\x{61C}\\x{200E}\\x{200F}"
                            + "\\x{202A}-\\x{202E}\\x{2066}-\\x{2069}]");

    private FileName() {}

    /** The name to store. It is empty when nothing is left, and then the page says so. */
    static String clean(String sent) {
        int folderEnd = Math.max(sent.lastIndexOf('/'), sent.lastIndexOf('\\'));
        String kept = REMOVED.matcher(sent.substring(folderEnd + 1)).replaceAll("");
        String name = Normalizer.normalize(kept, Normalizer.Form.NFC).strip();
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
