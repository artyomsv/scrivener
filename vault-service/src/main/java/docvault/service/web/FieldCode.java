package docvault.service.web;

import java.util.Locale;

/** What is wrong with one field of a request (docs/spec/README.md, section 11.1). */
public enum FieldCode {
    REQUIRED,
    TOO_LONG,
    TOO_LARGE,
    TOO_SMALL,
    WRONG_FORMAT,
    NOT_ALLOWED;

    /** The code as it is in the answer. */
    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
