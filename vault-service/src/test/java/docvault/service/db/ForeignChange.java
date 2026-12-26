package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;

/**
 * A change by a person who has all rights in the database, and not by our service. No trigger and
 * no policy stops it. It has its own connection and is stored at once.
 */
public final class ForeignChange {

    private ForeignChange() {}

    /**
     * Fails when it changes no row.
     *
     * @param sql one statement without its RETURNING
     */
    public static void make(String sql) throws IOException, InterruptedException {
        String changed =
                TestDatabase.shared()
                        .asSuperuser(
                                "SET session_replication_role = replica; "
                                        + sql
                                        + " RETURNING 'changed'");
        assertFalse(changed.isEmpty(), sql);
    }
}
