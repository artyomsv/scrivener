package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.db.OneConnection;
import docvault.service.db.RestoredDatabase;
import docvault.service.db.Sql;
import docvault.service.deletion.dao.DeletionPickDao;
import docvault.service.document.TestUploads.Rows;
import java.util.UUID;

/**
 * A restored database with made-up users, and the service in it. The storage is in memory.
 * AfterRestoreAtStartTest has a real one.
 */
final class RestoredService {

    /** The rows of other tests. Their tasks would run here too. */
    private static final String EMPTY =
            "TRUNCATE vault.app_user, vault.deletion_task, audit.access_log CASCADE";

    final RestoredDatabase database;
    final OneConnection connection;
    final TestDeletions test;
    final RestoredPlan plan;

    RestoredService(String name) throws Exception {
        database = RestoredDatabase.withRows(name);
        database.ask(EMPTY);
        connection = database.connect();
        test = new TestDeletions(connection);
        plan = new RestoredPlan(sql(), test.list);
    }

    Sql sql() {
        return connection.of(() -> "");
    }

    /** The step before the first start, which sets the mark. */
    void runTheScript() throws Exception {
        assertEquals(0, database.runScript("-v", "ai_cost=0").getExitCode());
    }

    /** One round of the tasks of records, as the service does it. */
    void round(AfterRestore restore) {
        new DeletionRun(
                        sql(),
                        new DeletionPickDao(),
                        test.steps(test.rows, test.files, test.store, test.list),
                        restore::settle)
                .round();
    }

    UUID vaultOf(String user) {
        return test.users.load(user).id().value();
    }

    UUID addEntry(String user, Rows upload) {
        return plan.addRecord(DeletionTarget.UPLOAD, vaultOf(user), upload.upload().value());
    }

    /** "marked" or "-", "confirmed" or "-". */
    String mark() throws Exception {
        return database.ask(
                "SELECT CASE WHEN restored_at IS NULL THEN '-' ELSE 'marked' END || ' '"
                        + " || CASE WHEN confirmed_list IS NULL THEN '-' ELSE 'confirmed' END"
                        + " FROM ops.installation");
    }

    /** Each test has its own one, so it always ends with this. */
    void close() throws Exception {
        connection.close();
        database.drop();
    }
}
