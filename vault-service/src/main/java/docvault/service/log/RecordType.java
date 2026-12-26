package docvault.service.log;

import java.util.regex.Pattern;

/** The kind of a locked record: the name of its table. It comes from code, never from a user. */
public record RecordType(String text) {

    private static final Pattern FORM = Pattern.compile("[a-z]+(?:_[a-z]+)*");

    public RecordType {
        if (!FORM.matcher(text).matches()) {
            throw new IllegalArgumentException("Not the form of a table name");
        }
    }
}
