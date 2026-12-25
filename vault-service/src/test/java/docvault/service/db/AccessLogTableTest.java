package docvault.service.db;

import static docvault.service.db.TestSql.actAs;
import static docvault.service.db.TestSql.ask;
import static docvault.service.db.TestSql.assertRefused;
import static docvault.service.db.TestSql.run;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.db.TestDatabase.Role;
import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.postgresql.util.PSQLException;

/**
 * T-ISO-08 for the access log, with raw SQL (docs/spec/02, sections 6.5, 7.1 and 7.3). The app
 * cannot change or delete a line or choose its time or number, and the clean-up role deletes only
 * old ones.
 */
@Covers("NFR-15")
class AccessLogTableTest {

    private static final String A = "TEST-log-a";
    private static final String B = "TEST-log-b";
    private static final String LOG_ID_OF_A = "00000000-0000-4000-8000-0000000000a1";
    private static final String LOG_ID_OF_B = "00000000-0000-4000-8000-0000000000b1";

    private static final List<String> CHANGES =
            List.of(
                    "UPDATE audit.access_log SET action = 'LOGOUT'",
                    "DELETE FROM audit.access_log",
                    "TRUNCATE audit.access_log");

    /** A line with a false date, and one with a number of its own. */
    private static final List<String> FALSE_LINES =
            List.of(
                    line("LOGIN", "now() - interval '2 years'"),
                    "INSERT INTO audit.access_log (id, log_user_id, action)"
                            + " OVERRIDING SYSTEM VALUE VALUES (-1, '"
                            + LOG_ID_OF_A
                            + "', 'LOGIN')");

    private static final String DELETE_ALL = "DELETE FROM audit.access_log";

    private static final String LINES_OF_A =
            "SELECT coalesce(string_agg(action, ' ' ORDER BY id), '') FROM audit.access_log"
                    + " WHERE log_user_id = '"
                    + LOG_ID_OF_A
                    + "'";

    /** One day before and after the limit of 12 months. */
    private static final String TOO_OLD = "now() - interval '12 months 1 day'";

    private static final String NOT_OLD = "now() - interval '12 months' + interval '1 day'";

    @BeforeAll
    static void migrate() {
        MigratedDatabase.prepare();
    }

    @BeforeEach
    void addTwoUsersAndThreeLines() throws IOException, InterruptedException, SQLException {
        run(Role.APP, actAs(A) + user(A, LOG_ID_OF_A));
        run(Role.APP, actAs(B) + user(B, LOG_ID_OF_B));
        // As the superuser, because the app cannot choose the time of a line.
        TestDatabase.shared()
                .asSuperuser(
                        String.join(
                                "; ",
                                line("LOGIN", TOO_OLD),
                                line("VAULT_CREATED", NOT_OLD),
                                line("LOGOUT", "now()")));
    }

    /** As the superuser, because no role of the app may delete a new line. */
    @AfterEach
    void deleteAll() throws IOException, InterruptedException, SQLException {
        TestDatabase.shared()
                .asSuperuser(
                        "DELETE FROM audit.access_log WHERE log_user_id IN ('%s', '%s')"
                                .formatted(LOG_ID_OF_A, LOG_ID_OF_B));
        for (String user : List.of(A, B)) {
            run(Role.APP, actAs(user) + "DELETE FROM vault.app_user");
        }
    }

    @Test
    void theAppCannotChangeOrDeleteALine() throws SQLException {
        assertEquals(List.of(), permitted(CHANGES));

        assertEquals(
                CHANGES,
                MigratedDatabase.whileChanged(
                        "GRANT UPDATE, DELETE, TRUNCATE ON audit.access_log TO docvault_app",
                        "REVOKE UPDATE, DELETE, TRUNCATE ON audit.access_log FROM docvault_app",
                        () -> permitted(CHANGES)));
    }

    /** The right on the whole table is the planted fault. To take it back takes the columns too. */
    @Test
    void theAppCannotChooseTheTimeOrTheNumberOfALine() throws SQLException {
        assertEquals(List.of(), permitted(FALSE_LINES));

        assertEquals(
                FALSE_LINES,
                MigratedDatabase.whileChanged(
                        "GRANT INSERT ON audit.access_log TO docvault_app",
                        "REVOKE INSERT ON audit.access_log FROM docvault_app; GRANT INSERT"
                                + " (log_user_id, action, reason, record_id, session_id)"
                                + " ON audit.access_log TO docvault_app",
                        () -> permitted(FALSE_LINES)));
        assertEquals(List.of(), permitted(FALSE_LINES));
    }

    @Test
    void theCleanUpRoleDeletesOnlyOldLines() throws SQLException {
        run(Role.LOGCLEAN, DELETE_ALL);

        assertEquals("VAULT_CREATED LOGOUT", ask(Role.APP, actAs(A) + LINES_OF_A));

        String left =
                MigratedDatabase.whileChanged(
                        "CREATE POLICY more ON audit.access_log FOR DELETE TO docvault_logclean"
                                + " USING (true)",
                        "DROP POLICY more ON audit.access_log",
                        () -> {
                            run(Role.LOGCLEAN, DELETE_ALL);
                            return ask(Role.APP, actAs(A) + LINES_OF_A);
                        });
        assertEquals("", left);
    }

    @Test
    void theCleanUpRoleSeesOnlyTheTimeOfOldLines() throws SQLException {
        String count = "SELECT count(at) FROM audit.access_log WHERE at ";

        assertEquals("1", ask(Role.LOGCLEAN, count + "<= " + TOO_OLD));
        assertEquals("0", ask(Role.LOGCLEAN, count + "> " + TOO_OLD));
        for (String column : List.of("*", "action", "log_user_id", "record_id", "session_id")) {
            assertRefused(Role.LOGCLEAN, "SELECT " + column + " FROM audit.access_log");
        }
        assertRefused(Role.LOGCLEAN, line("LOGIN", "now()"));
        assertRefused(Role.LOGCLEAN, "UPDATE audit.access_log SET at = now()");
        assertRefused(Role.LOGCLEAN, "TRUNCATE audit.access_log");
    }

    @Test
    void aUserReadsAndAddsOnlyTheOwnLines() throws SQLException {
        assertEquals("LOGIN VAULT_CREATED LOGOUT", ask(Role.APP, actAs(A) + LINES_OF_A));
        assertEquals("", ask(Role.APP, actAs(B) + LINES_OF_A));
        assertEquals("", ask(Role.APP, LINES_OF_A));
        assertRefused(Role.APP, actAs(B) + event("LOGIN", "NULL"));
        assertRefused(Role.APP, event("LOGIN", "NULL"));
        run(Role.APP, "BEGIN; " + actAs(A) + event("LOGIN", "NULL") + "; ROLLBACK");

        assertEquals(
                "LOGIN VAULT_CREATED LOGOUT",
                MigratedDatabase.whileChanged(
                        "CREATE POLICY more ON audit.access_log FOR SELECT USING (true)",
                        "DROP POLICY more ON audit.access_log",
                        () -> ask(Role.APP, actAs(B) + LINES_OF_A)));
    }

    @Test
    void aLineHasNoColumnForAText() throws SQLException {
        assertEquals(
                List.of(
                        "id bigint",
                        "at timestamp with time zone",
                        "log_user_id uuid",
                        "action text",
                        "reason text",
                        "record_id uuid",
                        "session_id uuid"),
                Catalog.columns().stream()
                        .filter(column -> column.table().equals("audit.access_log"))
                        .map(column -> column.name() + " " + column.type())
                        .toList());
    }

    /** The two columns of type TEXT take only the words of the fixed lists. */
    @ParameterizedTest
    @CsvSource({
        "access_log_action_ck, 'TEST note', NULL",
        "access_log_action_ck, login, NULL",
        "access_log_action_ck, LO, NULL",
        "access_log_action_ck, TEST_TEST_TEST_TEST_TEST_TEST_TEST_TEST_T, NULL",
        "access_log_reason_ck, LOGIN, 'IDLE'",
        "access_log_reason_ck, VAULT_LOCKED, 'TEST note'"
    })
    void aTextIsRefused(String constraint, String action, String reason) throws SQLException {
        String literal = reason.equals("NULL") ? reason : "'" + reason + "'";
        String add = actAs(A) + event(action, literal);

        PSQLException error = assertThrows(PSQLException.class, () -> run(Role.APP, add), add);

        assertEquals(constraint, error.getServerErrorMessage().getConstraint(), add);
        run(Role.APP, actAs(A) + event("VAULT_LOCKED", "'IDLE'"));
    }

    /** The statements of user A that no missing right stops. Each one is taken back. */
    private static List<String> permitted(List<String> statements) throws SQLException {
        List<String> permitted = new ArrayList<>();
        for (String change : statements) {
            try {
                run(Role.APP, "BEGIN; " + actAs(A) + change + "; ROLLBACK");
                permitted.add(change);
            } catch (SQLException e) {
                if (!TestSql.REFUSED.equals(e.getSQLState())) {
                    throw e;
                }
            }
        }
        return permitted;
    }

    private static String user(String sub, String logUserId) {
        return "INSERT INTO vault.app_user (sub, log_user_id) VALUES ('%s', '%s')"
                .formatted(sub, logUserId);
    }

    /** A line of user A with a chosen time. */
    private static String line(String action, String at) {
        return "INSERT INTO audit.access_log (log_user_id, action, at) VALUES ('%s', '%s', %s)"
                .formatted(LOG_ID_OF_A, action, at);
    }

    private static String event(String action, String reason) {
        return "INSERT INTO audit.access_log (log_user_id, action, reason) VALUES ('%s', '%s', %s)"
                .formatted(LOG_ID_OF_A, action, reason);
    }
}
