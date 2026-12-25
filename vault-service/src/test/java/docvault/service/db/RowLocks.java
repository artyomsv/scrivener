package docvault.service.db;

import java.io.IOException;

/** For a test that needs two transactions at the same time, in a known order. */
public final class RowLocks {

    private static final String WAITING = "SELECT count(*) FROM pg_locks WHERE NOT granted";

    private RowLocks() {}

    /** How many transactions wait for another one now. */
    public static int waiting() throws IOException, InterruptedException {
        return Integer.parseInt(TestDatabase.shared().asSuperuser(WAITING));
    }
}
