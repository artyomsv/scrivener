package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.service.db.TestDatabase.Role;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;

/** What each role of part 02, section 2, may do, and what the server refuses. */
class DatabaseRolesTest {
    private static final String REFUSED = "42501";
    private static final String WRONG_PASSWORD = "28P01";
    private static final String NOT_ALLOWED_TO_CONNECT = "28000";

    /** A table with grants and policies of the same kinds as in part 02, sections 7 and 13. */
    private static final String TABLE =
            """
            CREATE SCHEMA test_rights;
            CREATE TABLE test_rights.entry (
              id INT PRIMARY KEY, owner TEXT NOT NULL, at DATE NOT NULL, locked_text TEXT NOT NULL);
            ALTER TABLE test_rights.entry ENABLE ROW LEVEL SECURITY;
            ALTER TABLE test_rights.entry FORCE ROW LEVEL SECURITY;
            GRANT USAGE ON SCHEMA test_rights TO docvault_app, docvault_worker, docvault_logclean;
            GRANT SELECT, INSERT ON test_rights.entry TO docvault_app;
            GRANT SELECT (id, owner) ON test_rights.entry TO docvault_worker;
            GRANT SELECT (at), DELETE ON test_rights.entry TO docvault_logclean;
            CREATE POLICY own_rows ON test_rights.entry FOR ALL TO docvault_app
              USING (owner = current_setting('docvault.sub', true));
            CREATE POLICY work_rows ON test_rights.entry FOR SELECT TO docvault_worker USING (true);
            CREATE POLICY old_rows ON test_rights.entry FOR ALL TO docvault_logclean
              USING (at < DATE '1970-01-02');
            """;

    private static final String COUNT = "SELECT count(*) FROM test_rights.entry";

    private static final TestDatabase DATABASE = TestDatabase.shared();

    @BeforeAll
    static void makeTableAndRows() throws SQLException {
        run(Role.MIGRATE, TABLE);
        run(Role.APP, actAs("TEST-a") + insert(1, "TEST-a", "1970-01-01"));
        run(Role.APP, actAs("TEST-b") + insert(2, "TEST-b", "1970-01-03"));
    }

    @ParameterizedTest
    @EnumSource(Role.class)
    void aRoleLogsInOnlyWithItsPasswordAndTls(Role role) throws SQLException {
        assertEquals(role.login(), ask(role, "SELECT current_user"));
        assertEquals("t", ask(role, "SELECT ssl FROM pg_stat_ssl WHERE pid = pg_backend_pid()"));

        Properties wrongPassword = DATABASE.properties(role);
        wrongPassword.setProperty("password", "TEST-wrong");
        assertLoginFails(WRONG_PASSWORD, wrongPassword);

        Properties withoutTls = DATABASE.properties(role);
        withoutTls.setProperty("sslmode", "disable");
        assertLoginFails(NOT_ALLOWED_TO_CONNECT, withoutTls);
    }

    @ParameterizedTest
    @EnumSource(Role.class)
    void noRoleCanMakeRolesOrDatabases(Role role) {
        assertRefused(role, "CREATE ROLE test_role");
        assertRefused(role, "CREATE DATABASE test_database");
        assertRefused(role, "ALTER ROLE " + role.login() + " BYPASSRLS");
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, mode = EnumSource.Mode.EXCLUDE, names = "MIGRATE")
    void onlyMigrateCanMakeSchemasAndTables(Role role) {
        assertRefused(role, "CREATE SCHEMA test_more");
        assertRefused(role, "CREATE TABLE test_rights.more (id INT)");
        assertRefused(role, "CREATE TABLE public.more (id INT)");
        assertRefused(role, "CREATE TEMPORARY TABLE more (id INT)");
        assertRefused(role, "DROP SCHEMA test_rights CASCADE");
        assertRefused(role, "SET ROLE docvault_migrate");
    }

    @Test
    void onlyBackupHasBypassRlsAndNoRoleIsSuperuser() throws SQLException {
        String roles =
                "SELECT coalesce(string_agg(rolname, ' '), '') FROM pg_roles"
                        + " WHERE rolname LIKE 'docvault%' AND ";
        assertEquals("docvault_backup", ask(Role.APP, roles + "rolbypassrls"));
        assertEquals("", ask(Role.APP, roles + "(rolsuper OR rolcreatedb OR rolcreaterole)"));
    }

    @Test
    void migrateOwnsTheTableButReadsNoRow() throws SQLException {
        String owner = "SELECT tableowner FROM pg_tables WHERE schemaname = 'test_rights'";
        assertEquals("docvault_migrate", ask(Role.MIGRATE, owner));
        assertEquals("0", ask(Role.MIGRATE, COUNT));
    }

    @Test
    void appReadsAndWritesOnlyTheRowsOfItsUser() throws SQLException {
        assertEquals("0", ask(Role.APP, COUNT));
        assertEquals("1", ask(Role.APP, actAs("TEST-a") + COUNT));
        assertRefused(Role.APP, actAs("TEST-a") + insert(3, "TEST-b", "1970-01-01"));
        assertRefused(Role.APP, actAs("TEST-a") + "DELETE FROM test_rights.entry");
    }

    @Test
    void workerReadsOnlyItsNamedColumns() throws SQLException {
        assertEquals("2", ask(Role.WORKER, "SELECT count(id) FROM test_rights.entry"));
        assertRefused(Role.WORKER, "SELECT locked_text FROM test_rights.entry");
        assertRefused(Role.WORKER, insert(3, "TEST-a", "1970-01-01"));
    }

    @Test
    void logcleanDeletesOnlyOldRows() throws SQLException {
        try (Connection connection = DATABASE.connect(Role.LOGCLEAN);
                Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            assertEquals(1, statement.executeUpdate("DELETE FROM test_rights.entry"));
            connection.rollback();
        }
        assertRefused(Role.LOGCLEAN, "SELECT owner FROM test_rights.entry");
        assertRefused(Role.LOGCLEAN, insert(3, "TEST-a", "1970-01-01"));
    }

    @Test
    void backupReadsEachRowAndWritesNothing() throws SQLException {
        assertEquals("2", ask(Role.BACKUP, "SET row_security = off; " + COUNT));
        assertRefused(Role.BACKUP, insert(3, "TEST-a", "1970-01-01"));
        assertRefused(Role.BACKUP, "DELETE FROM test_rights.entry");
    }

    @ParameterizedTest
    @EnumSource(Role.class)
    void onlyAppAndWorkerHaveTimeLimits(Role role) throws SQLException {
        boolean limited = role == Role.APP || role == Role.WORKER;
        assertEquals(limited ? "15s" : "0", ask(role, "SHOW statement_timeout"));
        assertEquals(limited ? "5s" : "0", ask(role, "SHOW lock_timeout"));
        assertEquals(limited ? "30s" : "0", ask(role, "SHOW idle_in_transaction_session_timeout"));
    }

    @Test
    void anUnknownRoleHasNoRightOnTheDatabase() throws SQLException {
        for (String right : new String[] {"CONNECT", "CREATE", "TEMPORARY"}) {
            String question =
                    "SELECT has_database_privilege('public', 'docvault', '" + right + "')";
            assertEquals("f", ask(Role.APP, question), right);
        }
        assertEquals(
                "f", ask(Role.APP, "SELECT has_schema_privilege('public', 'public', 'USAGE')"));
    }

    private static String actAs(String user) {
        return "SET docvault.sub = '" + user + "'; ";
    }

    private static String insert(int id, String owner, String at) {
        return "INSERT INTO test_rights.entry VALUES (%d, '%s', '%s', 'TEST-')"
                .formatted(id, owner, at);
    }

    private static void run(Role role, String sql) throws SQLException {
        try (Connection connection = DATABASE.connect(role);
                Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    /** The first value of the last statement. */
    private static String ask(Role role, String sql) throws SQLException {
        try (Connection connection = DATABASE.connect(role);
                Statement statement = connection.createStatement()) {
            boolean rows = statement.execute(sql);
            while (!rows) {
                rows = statement.getMoreResults();
            }
            try (ResultSet result = statement.getResultSet()) {
                result.next();
                return result.getString(1);
            }
        }
    }

    private static void assertRefused(Role role, String sql) {
        SQLException error = assertThrows(SQLException.class, () -> run(role, sql), sql);
        assertEquals(REFUSED, error.getSQLState(), sql);
    }

    private static void assertLoginFails(String state, Properties properties) {
        SQLException error =
                assertThrows(
                        SQLException.class,
                        () -> DriverManager.getConnection(DATABASE.url(), properties));
        assertEquals(state, error.getSQLState());
    }
}
