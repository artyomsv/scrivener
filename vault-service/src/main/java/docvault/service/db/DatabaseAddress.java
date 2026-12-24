package docvault.service.db;

import java.util.regex.Pattern;

/** The form of an address of the database: jdbc:postgresql://host:port/name. */
final class DatabaseAddress {

    /** Host, port and name only. A parameter could turn off TLS or the check of the certificate. */
    private static final Pattern FORM =
            Pattern.compile("jdbc:postgresql://[A-Za-z0-9.-]+(?::[0-9]{1,5})?/[A-Za-z0-9_-]+");

    private DatabaseAddress() {}

    static boolean isValid(String url) {
        return FORM.matcher(url).matches();
    }
}
