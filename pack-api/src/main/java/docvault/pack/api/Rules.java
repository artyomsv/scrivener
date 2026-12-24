package docvault.pack.api;

import java.util.List;
import java.util.Optional;

/** The checks of the records. A message names the field and never shows its value. */
final class Rules {

    private Rules() {}

    static void check(boolean kept, String fault) {
        if (!kept) {
            throw new IllegalArgumentException(fault);
        }
    }

    static void text(String value, String name) {
        check(value != null && !value.isBlank(), name + " is empty");
    }

    static void currency(String value) {
        text(value, "currency");
        check(value.matches("[A-Z]{3}"), "currency is no code of three letters");
    }

    /** A missing text is an empty Optional, never an empty text. */
    static void optionalText(Optional<String> value, String name) {
        value.ifPresent(text -> text(text, name));
    }

    static List<String> texts(List<String> values, String name) {
        values.forEach(value -> text(value, name));
        return List.copyOf(values);
    }
}
