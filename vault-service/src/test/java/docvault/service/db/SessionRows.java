package docvault.service.db;

import java.io.IOException;
import java.util.UUID;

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
    public static void set(String sub, String values) {
        run("UPDATE session.vault_session SET %s WHERE sub = '%s'".formatted(values, sub));
    }

    /** Changes one unlock check in the same way. */
    public static void setCheck(UUID id, String values) {
        run("UPDATE session.unlock_check SET %s WHERE id = '%s'".formatted(values, id));
    }

    private static void run(String sql) {
        try {
            TestDatabase.shared().asSuperuser(sql);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
