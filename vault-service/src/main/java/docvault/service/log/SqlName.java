package docvault.service.log;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A SQLSTATE, or the name of a constraint of our schema. Its form leaves no room for a sentence.
 */
public record SqlName(String text) {

    private static final Pattern FORM = Pattern.compile("[0-9A-Z]{5}|[a-z][a-z0-9_]{0,62}");

    public SqlName {
        if (!FORM.matcher(text).matches()) {
            throw new IllegalArgumentException("Neither a SQLSTATE nor the name of a constraint");
        }
    }

    /** Empty for a text of another form. */
    public static Optional<SqlName> of(String text) {
        return FORM.matcher(text).matches() ? Optional.of(new SqlName(text)) : Optional.empty();
    }
}
