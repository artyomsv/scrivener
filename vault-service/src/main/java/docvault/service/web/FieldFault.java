package docvault.service.web;

import java.util.regex.Pattern;

/**
 * One wrong field of a request.
 *
 * @param name the name in our API. It is never a text of the client
 */
public record FieldFault(String name, FieldCode code) {

    private static final Pattern NAME = Pattern.compile("[a-z][A-Za-z0-9]*");

    public FieldFault {
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Not the name of a field");
        }
    }
}
