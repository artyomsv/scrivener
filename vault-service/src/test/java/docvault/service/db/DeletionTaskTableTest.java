package docvault.service.db;

import static docvault.service.db.TestSql.actAs;
import static docvault.service.db.TestSql.ask;
import static docvault.service.db.TestSql.assertRefused;
import static docvault.service.db.TestSql.run;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.db.TestDatabase.Role;
import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.postgresql.util.PSQLException;

/**
 * The table vault.deletion_task with raw SQL (docs/spec/02, sections 6.8 and 7). RowRulesTest,
 * WallAttackTest and WorkerRightsTest look at its policies and at each right of the worker.
 */
@Covers("NFR-12")
class DeletionTaskTableTest {

    private static final String USER = actAs("TEST-deletion-a");
    private static final String OTHER_USER = actAs("TEST-deletion-b");
    private static final String COUNT = "SELECT count(*) FROM vault.deletion_task";

    /** Each right on the whole table, and each right on a column, that the app has. */
    private static final String RIGHTS =
            """
            SELECT string_agg(a.privilege_type, ' ' ORDER BY a.privilege_type)
              FROM pg_class t CROSS JOIN aclexplode(t.relacl) a
             WHERE t.oid = 'vault.deletion_task'::regclass
               AND a.grantee = 'docvault_app'::regrole
            UNION ALL
            SELECT string_agg(a.privilege_type || ' ' || c.attname, ', ' ORDER BY c.attname)
              FROM pg_attribute c CROSS JOIN aclexplode(c.attacl) a
             WHERE c.attrelid = 'vault.deletion_task'::regclass
               AND a.grantee = 'docvault_app'::regrole
            """;

    private static final String CHANGE =
            """
            WITH changed AS (UPDATE vault.deletion_task SET step = 'OBJECTS' RETURNING 1)
            SELECT count(*) FROM changed
            """;

    private static final String DELETE =
            """
            WITH gone AS (DELETE FROM vault.deletion_task RETURNING 1) SELECT count(*) FROM gone
            """;

    /** Both users have one task. */
    @BeforeAll
    static void addRows() throws SQLException {
        MigratedDatabase.prepare();
        for (String sub : List.of("TEST-deletion-a", "TEST-deletion-b")) {
            run(
                    Role.APP,
                    actAs(sub)
                            + "INSERT INTO vault.app_user (sub, log_user_id)"
                            + " VALUES ('"
                            + sub
                            + "', gen_random_uuid());"
                            + "INSERT INTO vault.vault (id, owner_sub)"
                            + " VALUES (gen_random_uuid(), '"
                            + sub
                            + "');"
                            + task("'UPLOAD', gen_random_uuid(), 'NEW', 'PLANNED', NULL"));
        }
    }

    @AfterAll
    static void deleteAll() throws SQLException {
        for (String user : List.of(USER, OTHER_USER)) {
            run(
                    Role.APP,
                    user
                            + "DELETE FROM vault.deletion_task; DELETE FROM vault.vault;"
                            + " DELETE FROM vault.app_user");
        }
    }

    @Test
    void theAppHasOnlyTheRightsThatItNeeds() throws SQLException {
        assertEquals(
                List.of(
                        List.of("DELETE INSERT SELECT"),
                        List.of("UPDATE finished_at, UPDATE state, UPDATE step")),
                TestSql.rows(Role.APP, RIGHTS));
    }

    /** Else a task for one record could become the deletion of another one. */
    @ParameterizedTest
    @ValueSource(
            strings = {"id", "sub", "vault_id", "target_type", "target_id", "created_at", "due_at"})
    void theOtherColumnsNeverChange(String column) {
        assertRefused(
                Role.APP, USER + "UPDATE vault.deletion_task SET %1$s = %1$s".formatted(column));
    }

    /** T-ISO-04: raw SQL without a filter. */
    @Test
    void aUserReachesOnlyTheOwnRow() throws SQLException {
        String ofOthers = " WHERE sub <> 'TEST-deletion-b'";

        assertEquals("1", ask(Role.APP, OTHER_USER + COUNT));
        assertEquals("0", ask(Role.APP, OTHER_USER + COUNT + ofOthers));
        assertEquals("1", ask(Role.APP, OTHER_USER + "BEGIN; " + CHANGE));
        assertEquals("1", ask(Role.APP, OTHER_USER + "BEGIN; " + DELETE));
        for (String nobody : List.of("", actAs(""))) {
            assertEquals("0", ask(Role.APP, nobody + COUNT));
            assertEquals("0", ask(Role.APP, nobody + "BEGIN; " + CHANGE));
            assertEquals("0", ask(Role.APP, nobody + "BEGIN; " + DELETE));
        }
    }

    /** T-ISO-06. The delete list takes the vault and the target from the task. */
    @Test
    void aTaskNeverNamesTheVaultOrTheUserOfAnother() throws SQLException {
        String vaultOfA = ask(Role.APP, USER + "SELECT id FROM vault.vault");
        String insert =
                "INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, target_id)"
                        + " VALUES (gen_random_uuid(), '%s', '%s', 'UPLOAD', gen_random_uuid())";

        assertRefused(Role.APP, OTHER_USER + insert.formatted("TEST-deletion-b", vaultOfA));
        assertRefused(Role.APP, OTHER_USER + insert.formatted("TEST-deletion-a", vaultOfA));
        run(
                Role.APP,
                "BEGIN; " + USER + insert.formatted("TEST-deletion-a", vaultOfA) + "; ROLLBACK");
    }

    @Test
    void theWorkerFindsAllTasksAndSetsNoStepAndNoTime() throws SQLException {
        String both = COUNT + " WHERE sub IN ('TEST-deletion-a', 'TEST-deletion-b')";

        assertEquals("2", ask(Role.WORKER, both));
        assertRefused(Role.WORKER, "UPDATE vault.deletion_task SET step = step");
        assertRefused(Role.WORKER, "UPDATE vault.deletion_task SET state = state");
        for (String column : List.of("step", "due_at", "finished_at")) {
            assertRefused(
                    Role.WORKER,
                    "INSERT INTO vault.deletion_task (id, " + column + ") VALUES (NULL, DEFAULT)");
        }
        assertRefused(Role.LOGCLEAN, COUNT);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "type_ck | 'TEST', gen_random_uuid(), 'NEW', 'PLANNED', NULL",
                "target_ck | 'UPLOAD', NULL, 'NEW', 'PLANNED', NULL",
                "target_ck | 'ACCOUNT', gen_random_uuid(), 'NEW', 'PLANNED', NULL",
                "step_ck | 'UPLOAD', gen_random_uuid(), 'TEST', 'PLANNED', NULL",
                "state_ck | 'UPLOAD', gen_random_uuid(), 'NEW', 'TEST', NULL",
                "done_ck | 'UPLOAD', gen_random_uuid(), 'LISTED', 'DONE', NULL",
                "done_ck | 'UPLOAD', gen_random_uuid(), 'ROWS', 'RUNNING', now()"
            })
    void aWrongRowIsRefused(String constraint, String values) {
        assertConstraint("deletion_task_" + constraint, task(values));
    }

    /** Only an account can end before it has a vault. */
    @Test
    void aRecordHasAVault() throws SQLException {
        String insert =
                "INSERT INTO vault.deletion_task (id, sub, target_type, target_id)"
                        + " VALUES (gen_random_uuid(), 'TEST-deletion-a', %s)";

        assertConstraint("deletion_task_vault_ck", insert.formatted("'UPLOAD', gen_random_uuid()"));
        run(Role.APP, "BEGIN; " + USER + insert.formatted("'ACCOUNT', NULL") + "; ROLLBACK");
    }

    @Test
    void anAccountHasOneOpenTask() throws SQLException {
        String open = task("'ACCOUNT', NULL, 'NEW', 'PLANNED', NULL") + "; ";
        String ended = task("'ACCOUNT', NULL, 'NEW', 'CANCELLED', now()") + "; ";

        run(Role.APP, "BEGIN; " + USER + ended + ended + open + "ROLLBACK");
        assertConstraint("deletion_task_one_account_uq", "BEGIN; " + open + open);
    }

    private static void assertConstraint(String constraint, String sql) {
        PSQLException error =
                assertThrows(PSQLException.class, () -> run(Role.APP, USER + sql), sql);
        assertEquals(constraint, error.getServerErrorMessage().getConstraint(), sql);
    }

    /** The values: target type, target ID, step, state, end time. */
    private static String task(String values) {
        return "INSERT INTO vault.deletion_task"
                + " (id, sub, vault_id, target_type, target_id, step, state, finished_at)"
                + " SELECT gen_random_uuid(), owner_sub, id, "
                + values
                + " FROM vault.vault";
    }
}
