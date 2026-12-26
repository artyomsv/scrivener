package docvault.service.web;

import java.text.Normalizer;
import java.util.Optional;

/**
 * The one rule for a text that a person wrote (docs/spec/03, sections 1 and 8). The answer is the
 * text to store, or empty when nothing is left of it.
 */
public final class Texts {

    // L23
    public static final int LINE = 200;
    static final int NOTE = 4_000;

    private static final int LINE_FEED = '\n';

    private Texts() {}

    /** A name, a label or an issuer. */
    public static Optional<String> line(String field, String text) {
        return read(field, text, LINE, -1);
    }

    /** A note or a question. It can have more than one line. */
    public static Optional<String> note(String field, String text) {
        return read(field, text, NOTE, LINE_FEED);
    }

    private static Optional<String> read(String field, String text, int most, int permitted) {
        if (text == null) {
            return Optional.empty();
        }
        String clean = Normalizer.normalize(text, Normalizer.Form.NFC).strip();
        if (clean.codePoints().anyMatch(sign -> sign != permitted && isRefused(sign))) {
            throw Refusal.ofField(field, FieldCode.WRONG_FORMAT);
        }
        if (clean.codePointCount(0, clean.length()) > most) {
            throw Refusal.ofField(field, FieldCode.TOO_LONG);
        }
        return clean.isEmpty() ? Optional.empty() : Optional.of(clean);
    }

    /** A control character, or one half of a character. A half has no form in UTF-8. */
    private static boolean isRefused(int sign) {
        int type = Character.getType(sign);
        return type == Character.CONTROL || type == Character.SURROGATE;
    }
}
