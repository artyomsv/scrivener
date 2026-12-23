package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.db.TestDatabase.Role;
import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container.ExecResult;

/** How deploy/postgres/01-roles.sh behaves when it runs again and when something is wrong. */
class RoleScriptTest {
    /** Everything that the script sets, with the stored form of the passwords. */
    private static final String STATE =
            """
            SELECT concat_ws('|', 'role', rolname, rolsuper, rolinherit, rolcreaterole, rolcreatedb,
                             rolcanlogin, rolreplication, rolbypassrls, rolconnlimit, rolpassword,
                             rolvaliduntil)
              FROM pg_authid WHERE rolname LIKE 'docvault%'
            UNION ALL
            SELECT concat_ws('|', 'setting', setrole::regrole, setdatabase, setconfig)
              FROM pg_db_role_setting
            UNION ALL
            SELECT concat_ws('|', 'member', roleid::regrole, member::regrole, admin_option,
                             inherit_option, set_option)
              FROM pg_auth_members
            UNION ALL
            SELECT concat_ws('|', 'database', datname, datacl) FROM pg_database
            UNION ALL
            SELECT concat_ws('|', 'schema', nspname, nspacl) FROM pg_namespace
             WHERE nspname = 'public'
            ORDER BY 1
            """;

    private static final String BYPASS_ROLES =
            "SELECT string_agg(rolname, ' ' ORDER BY rolname) FROM pg_roles"
                    + " WHERE rolbypassrls AND rolname LIKE 'docvault%'";

    private static TestDatabase database;

    @BeforeAll
    static void startDatabase() {
        database = TestDatabase.start();
    }

    @AfterAll
    static void stopDatabase() throws IOException {
        database.close();
    }

    @Test
    void aSecondRunChangesNothing() throws Exception {
        String before = database.asSuperuser(STATE);
        assertTrue(before.contains("role|docvault_backup"), "the state holds the roles");

        assertWorks(run());

        assertEquals(before, database.asSuperuser(STATE));
    }

    @Test
    void aRunRepairsARoleThatIsTooStrong() throws Exception {
        String before = database.asSuperuser(STATE);
        database.asSuperuser("ALTER ROLE docvault_app BYPASSRLS");
        assertEquals("docvault_app docvault_backup", database.asSuperuser(BYPASS_ROLES));
        assertNotEquals(before, database.asSuperuser(STATE), "the check sees the planted fault");

        assertWorks(run());

        assertEquals("docvault_backup", database.asSuperuser(BYPASS_ROLES));
        assertEquals(before, database.asSuperuser(STATE));
    }

    @Test
    void aNewPasswordFileReplacesThePassword() throws Exception {
        Properties old = database.properties(Role.WORKER);
        database.writePasswordFile(Role.WORKER, TestDatabase.newPassword());

        ExecResult result = run();

        assertWorks(result);
        assertEquals(
                "docvault_worker: password set\n01-roles.sh: the five roles are ready\n",
                result.getStdout());
        try (Connection connection = database.connect(Role.WORKER)) {
            assertTrue(connection.isValid(5));
        }
        assertThrows(SQLException.class, () -> DriverManager.getConnection(database.url(), old));
        assertNoPassword(result.getStdout() + result.getStderr());
    }

    @Test
    void anEmptyPasswordFileStopsTheScript() throws Exception {
        String before = database.asSuperuser(STATE);
        String password = database.password(Role.LOGCLEAN);
        database.writePasswordFile(Role.LOGCLEAN, "");
        try {
            ExecResult result = run();

            assertEquals(1, result.getExitCode());
            assertEquals(
                    "01-roles.sh: /run/secrets/db_logclean is missing or empty\n",
                    result.getStderr());
            assertEquals(before, database.asSuperuser(STATE));
        } finally {
            database.writePasswordFile(Role.LOGCLEAN, password);
        }
    }

    @Test
    void aServerThatChecksNoPasswordIsRefused() throws Exception {
        ExecResult result = database.runRoleScript(TestDatabase.SOCKET);

        assertEquals(1, result.getExitCode());
        assertTrue(result.getStderr().contains("with a wrong password"), result.getStderr());
    }

    @Test
    void noPasswordIsInTheOutputOrInTheLog() throws Exception {
        ExecResult first = database.firstRun();
        ExecResult second = run();

        assertTrue(first.getStdout().contains("docvault_app: password set"), first.getStdout());
        assertNoPassword(first.getStdout() + first.getStderr());
        assertNoPassword(second.getStdout() + second.getStderr());
        database.asSuperuser("SELECT 'CANARY-statement'");
        String log = database.log();
        assertTrue(log.contains("CANARY-statement"), "the server logs each statement");
        assertNoPassword(log);
        assertTrue(
                holdsPassword("CANARY-" + database.password(Role.APP)), "a planted one is found");
    }

    private static ExecResult run() throws IOException, InterruptedException {
        return database.runRoleScript("localhost");
    }

    private static void assertWorks(ExecResult result) {
        assertEquals(0, result.getExitCode(), result.getStderr());
    }

    private static void assertNoPassword(String text) {
        assertFalse(holdsPassword(text), "a password is in the text");
    }

    private static boolean holdsPassword(String text) {
        for (Role role : Role.values()) {
            if (text.contains(database.password(role))) {
                return true;
            }
        }
        return false;
    }
}
