package docvault.service.db;

import static docvault.service.db.TestSql.actAs;
import static docvault.service.db.TestSql.ask;
import static docvault.service.db.TestSql.assertRefused;
import static docvault.service.db.TestSql.run;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.db.TestDatabase.Role;
import java.sql.SQLException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** The rights on the schemas and on vault.app_user after V1 and V2 (part 02, sections 3 and 7). */
class AccountUserTest {

    private static final String COUNT = "SELECT count(*) FROM vault.app_user";
    private static final String NAMES =
            "SELECT string_agg(sub, ' ' ORDER BY sub) FROM vault.app_user";

    @BeforeAll
    static void addTwoUsers() throws SQLException {
        MigratedDatabase.prepare();
        run(Role.APP, actAs("TEST-a") + insert("TEST-a"));
        run(Role.APP, actAs("TEST-b") + insert("TEST-b"));
    }

    @AfterAll
    static void deleteBothUsers() throws SQLException {
        run(Role.APP, actAs("TEST-a") + "DELETE FROM vault.app_user");
        run(Role.APP, actAs("TEST-b") + "DELETE FROM vault.app_user");
    }

    @Test
    void withoutAUserThereIsNoRow() throws SQLException {
        assertEquals("0", ask(Role.APP, COUNT));
        assertEquals("0", ask(Role.APP, actAs("") + COUNT));
        assertRefused(Role.APP, insert("TEST-c"));
    }

    @Test
    void aUserSeesOnlyTheOwnRow() throws SQLException {
        assertEquals("TEST-a", ask(Role.APP, actAs("TEST-a") + NAMES));
        assertEquals("TEST-b", ask(Role.APP, actAs("TEST-b") + NAMES));
        assertEquals("0", ask(Role.APP, actAs("TEST-c") + COUNT));
    }

    @Test
    void aUserChangesOnlyTheOwnRow() throws SQLException {
        String actAsA = actAs("TEST-a");

        assertRefused(Role.APP, actAsA + insert("TEST-c"));
        assertRefused(Role.APP, actAsA + "UPDATE vault.app_user SET sub = 'TEST-c'");
        String update = "UPDATE vault.app_user SET language = 'de'";
        assertEquals("0", ask(Role.APP, actAsA + countOf(update)));
        assertEquals("0", ask(Role.APP, actAsA + countOf("DELETE FROM vault.app_user")));
        assertEquals("en", ask(Role.APP, actAs("TEST-b") + "SELECT language FROM vault.app_user"));
    }

    /** The backup shows that both rows exist, so an empty answer of the owner is no accident. */
    @Test
    void theOwnerOfTheTableSeesNoRow() throws SQLException {
        assertEquals("2", ask(Role.BACKUP, "SET row_security = off; " + COUNT));
        assertEquals("0", ask(Role.MIGRATE, COUNT));
    }

    @Test
    void workerAndLogcleanHaveNoRightOnTheTable() {
        assertRefused(Role.WORKER, COUNT);
        assertRefused(Role.LOGCLEAN, COUNT);
    }

    @Test
    void theTableHasExactlyTheRulesOfTheSpecification() throws SQLException {
        assertEquals(
                "true true",
                ask(
                        Role.APP,
                        "SELECT concat_ws(' ', relrowsecurity::text, relforcerowsecurity::text)"
                                + " FROM pg_class WHERE oid = 'vault.app_user'::regclass"));
        assertEquals(
                "user_rows PERMISSIVE ALL {docvault_app}",
                ask(
                        Role.APP,
                        "SELECT string_agg(concat_ws(' ', policyname, permissive, cmd, roles), ',')"
                                + " FROM pg_policies"
                                + " WHERE schemaname = 'vault' AND tablename = 'app_user'"));
    }

    @ParameterizedTest
    @EnumSource(
            value = Role.class,
            names = {"APP", "WORKER", "LOGCLEAN"})
    void onlyMigrateCanChangeTheSchemasAndTheHistory(Role role) {
        for (String schema : new String[] {"vault", "session", "corpus", "audit", "ops"}) {
            assertRefused(role, "CREATE TABLE " + schema + ".more (id INT)");
        }
        assertRefused(role, "SELECT script FROM ops.flyway_schema_history");
        assertRefused(role, "UPDATE ops.flyway_schema_history SET version = '1'");
        assertRefused(role, "DELETE FROM ops.flyway_schema_history");
        assertRefused(role, "ALTER TABLE vault.app_user DISABLE ROW LEVEL SECURITY");
    }

    /** The start check reads the version as the worker. */
    @Test
    void onlyTheWorkerReadsTheVersionOfTheSchema() throws SQLException {
        String version = "SELECT count(version) FROM ops.flyway_schema_history WHERE success";

        assertEquals(
                Integer.toString(StartState.SCHEMA_OF_THIS_BUILD), ask(Role.WORKER, version));
        assertRefused(Role.APP, version);
        assertRefused(Role.LOGCLEAN, version);
    }

    /** The role for backups can use each schema, but not each function. */
    @Test
    void onlyTheWorkerAsksForTheOldestApp() throws SQLException {
        String oldest = "SELECT ops.oldest_app_schema() > 0";

        assertEquals("t", ask(Role.WORKER, oldest));
        assertRefused(Role.APP, oldest);
        assertRefused(Role.LOGCLEAN, oldest);
        assertRefused(Role.BACKUP, oldest);
    }

    /** How many rows of the other user the statement reaches. */
    private static String countOf(String change) {
        return "WITH changed AS (%s WHERE sub = 'TEST-b' RETURNING 1) SELECT count(*) FROM changed"
                .formatted(change);
    }

    private static String insert(String user) {
        return "INSERT INTO vault.app_user (sub, log_user_id) VALUES ('%s', gen_random_uuid())"
                .formatted(user);
    }
}
