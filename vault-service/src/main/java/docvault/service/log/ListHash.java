package docvault.service.log;

import java.util.Optional;
import java.util.regex.Pattern;

/** The SHA-256 of the whole delete list (docs/spec/02, section 14.3). It says nothing about it. */
public record ListHash(String text) {

    private static final Pattern FORM = Pattern.compile("[0-9a-f]{64}");

    public ListHash {
        if (!FORM.matcher(text).matches()) {
            throw new IllegalArgumentException("A hash has 64 hexadecimal characters");
        }
    }

    /** Empty when the text has another form. */
    public static Optional<ListHash> of(String text) {
        return FORM.matcher(text).matches() ? Optional.of(new ListHash(text)) : Optional.empty();
    }
}
