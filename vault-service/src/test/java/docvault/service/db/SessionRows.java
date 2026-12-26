package docvault.service.db;

import java.io.IOException;

/**
 * Changes of session rows that the service itself has no right to make, for example their login.
 */
public final class SessionRows {

    private SessionRows() {}

    /**
     * Changes all sessions of the user, as the superuser.
     *
     * @param values the part of the statement after SET
     */
    public static void set(String sub, String values) throws IOException, InterruptedException {
        TestDatabase.shared()
                .asSuperuser(
                        "UPDATE session.vault_session SET %s WHERE sub = '%s'"
                                .formatted(values, sub));
    }
}
