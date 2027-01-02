package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import docvault.arch.Covers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container.ExecResult;

/** T-OPS-19: the mark that after-restore.sql gives a restored database (docs/spec/02, 14.3). */
@Covers("NFR-54")
class AfterRestoreMarkTest {

    private static final String MARK =
            "SELECT restored_at IS NULL, restored_at = 'epoch', confirmed_list IS NULL"
                    + " FROM ops.installation";

    private RestoredDatabase database;

    @BeforeEach
    void restore() throws Exception {
        database = RestoredDatabase.withRows("test_restore_mark");
    }

    @AfterEach
    void drop() throws Exception {
        database.drop();
    }

    /** Else nothing would say that the delete list must be read. */
    @Test
    void aBackupFromBeforeTheMarkIsRefused() throws Exception {
        database.ask("ALTER TABLE ops.installation DROP COLUMN restored_at");

        ExecResult result = database.runScript("-v", "ai_cost=0");

        assertNotEquals(0, result.getExitCode());
        assertEquals(
                "this backup is older than V20. Run \"migrate\" first",
                result.getStderr().lines().findFirst().orElse("").replaceFirst(".*\\.sql: ", ""));
    }

    /** The yes that somebody gave after an older restore is for another list. */
    @Test
    void eachRunSetsTheMarkAndTakesBackTheYes() throws Exception {
        assertEquals("t||t", database.ask(MARK));

        run();
        assertEquals("f|f|t", database.ask(MARK));

        database.ask(
                "UPDATE ops.installation"
                        + " SET restored_at = 'epoch', confirmed_list = repeat('0', 64)");
        run();
        assertEquals("f|t|t", database.ask(MARK), "the first time stays");
    }

    private void run() throws Exception {
        ExecResult result = database.runScript("-v", "ai_cost=0");
        assertEquals(0, result.getExitCode(), result.getStderr());
    }
}
