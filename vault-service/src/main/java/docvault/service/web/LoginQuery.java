package docvault.service.web;

import java.util.Arrays;
import java.util.Optional;

/**
 * The queries that the login path permits, letter by letter (docs/spec/01, section 12.1). Quarkus
 * gives both parameters to Keycloak, so no text of a request may come through.
 */
public enum LoginQuery {
    NONE(""),
    GERMAN("ui_locales=de"),
    ENGLISH("ui_locales=en"),
    FRESH("prompt=login"),
    FRESH_GERMAN("prompt=login&ui_locales=de"),
    FRESH_ENGLISH("prompt=login&ui_locales=en");

    private final String text;

    LoginQuery(String text) {
        this.text = text;
    }

    /** Empty when the path does not permit this query. */
    public static Optional<LoginQuery> of(String query) {
        String wanted = query == null ? "" : query;
        return Arrays.stream(values()).filter(known -> known.text.equals(wanted)).findFirst();
    }

    public String text() {
        return text;
    }

    /** The person must type the password again. */
    public boolean wantsAFreshLogin() {
        return this == FRESH || this == FRESH_GERMAN || this == FRESH_ENGLISH;
    }
}
