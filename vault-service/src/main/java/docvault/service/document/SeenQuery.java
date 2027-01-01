package docvault.service.document;

import docvault.service.web.FieldCode;
import docvault.service.web.FieldFault;
import docvault.service.web.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Reads the query of a deletion: what the person saw in the dialog (docs/spec/03, section 6). It
 * collects each fault, so the answer names all of them.
 */
final class SeenQuery {

    // A longer number is over each limit of an int.
    private static final Pattern NUMBER = Pattern.compile("[0-9]{1,9}");

    private final List<FieldFault> faults = new ArrayList<>();

    int number(String name, String text) {
        if (text == null) {
            faults.add(new FieldFault(name, FieldCode.REQUIRED));
            return 0;
        }
        if (!NUMBER.matcher(text).matches()) {
            faults.add(new FieldFault(name, FieldCode.WRONG_FORMAT));
            return 0;
        }
        return Integer.parseInt(text);
    }

    boolean isTrue(String name, String text) {
        if (text == null) {
            faults.add(new FieldFault(name, FieldCode.REQUIRED));
        } else if (!text.equals("true") && !text.equals("false")) {
            faults.add(new FieldFault(name, FieldCode.NOT_ALLOWED));
        }
        return "true".equals(text);
    }

    /** The only parameter that may be missing. */
    boolean isFrozenConfirmed(String text) {
        if (text != null && !text.equals("frozen")) {
            faults.add(new FieldFault("confirm", FieldCode.NOT_ALLOWED));
        }
        return text != null;
    }

    void requireNoFault() {
        if (!faults.isEmpty()) {
            throw Refusal.ofFields(faults);
        }
    }
}
