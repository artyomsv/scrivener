package docvault.service.log;

import java.util.regex.Pattern;

/**
 * The ID of a pack, in the form that the start check wants. It comes from code, never from a user.
 */
public record PackId(String text) {

    private static final Pattern FORM = Pattern.compile("[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*");

    public PackId {
        if (!FORM.matcher(text).matches()) {
            throw new IllegalArgumentException("Not the form of a pack ID");
        }
    }
}
