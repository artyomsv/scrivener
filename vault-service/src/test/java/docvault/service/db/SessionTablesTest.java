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
import org.postgresql.util.PSQLException;

/**
 * The tables of the schema session with raw SQL (docs/spec/02, sections 6.4 and 7). RowRulesTest,
 * WallAttackTest and WorkerRightsTest look at their policies and at each right of the worker.
 */
@Covers("NFR-12")
class SessionTablesTest {

    private static final String USER = actAs("TEST-session-tables");

    /** Each right on a whole table that somebody else than the owner has. */
    private static final String RIGHTS =
            """
            SELECT concat_ws(' ', c.relname, pg_get_userbyid(a.grantee),
                             string_agg(a.privilege_type, ' ' ORDER BY a.privilege_type))
              FROM pg_class c
             CROSS JOIN aclexplode(c.relacl) a
             WHERE c.oid IN ('session.vault_session'::regclass, 'session.unlock_check'::regclass)
               AND a.grantee <> c.relowner
             GROUP BY c.relname, a.grantee
             ORDER BY 1
            """;

    /** Each column that the app may change. */
    private static final String CHANGEABLE =
            """
            SELECT c.relname || '.' || a.attname
              FROM pg_class c
              JOIN pg_attribute a ON a.attrelid = c.oid
             WHERE c.oid IN ('session.vault_session'::regclass, 'session.unlock_check'::regclass)
               AND a.attnum > 0 AND NOT a.attisdropped
               AND has_column_privilege('docvault_app', c.oid, a.attnum, 'UPDATE')
             ORDER BY 1
            """;

    /** The backup leaves out the rows of an UNLOGGED table, and only of such a table. */
    private static final String IN_THE_BACKUP =
            """
            SELECT coalesce(string_agg(relname::text, ' ' ORDER BY relname), 'none') FROM pg_class
             WHERE relnamespace = 'session'::regnamespace AND relkind IN ('r', 'p')
               AND relpersistence <> 'u'
            """;

    private static final String COUNT =
            "SELECT (SELECT count(*) FROM session.vault_session)"
                    + " + (SELECT count(*) FROM session.unlock_check)";

    @BeforeAll
    static void addRows() throws SQLException {
        MigratedDatabase.prepare();
        run(
                Role.APP,
                USER
                        + "INSERT INTO vault.app_user (sub, log_user_id)"
                        + " VALUES ('TEST-session-tables', gen_random_uuid());"
                        + "INSERT INTO vault.vault (id, owner_sub)"
                        + " VALUES (gen_random_uuid(), 'TEST-session-tables');"
                        + session("sha256('TEST-first'), 'TEST', 'OTHER', now()")
                        + ";"
                        + check("'UNLOCK', 'STARTED', NULL"));
    }

    @AfterAll
    static void deleteAll() throws SQLException {
        run(Role.APP, USER + "DELETE FROM vault.vault; DELETE FROM vault.app_user");
    }

    /** The worker reads single columns. WorkerRightsTest compares them with the specification. */
    @Test
    void theWorkerCanOnlyDelete() throws SQLException {
        assertEquals(
                List.of(
                        List.of("unlock_check docvault_app DELETE INSERT SELECT"),
                        List.of("unlock_check docvault_worker DELETE"),
                        List.of("vault_session docvault_app DELETE INSERT SELECT"),
                        List.of("vault_session docvault_worker DELETE")),
                TestSql.rows(Role.APP, RIGHTS));
        assertRefused(Role.WORKER, "SELECT locked_vault_key FROM session.vault_session");
        assertRefused(Role.WORKER, "SELECT * FROM session.vault_session");
        assertRefused(Role.WORKER, "SELECT purpose FROM session.unlock_check");
        assertRefused(Role.WORKER, "UPDATE session.vault_session SET idle_ends_at = now()");
        assertRefused(Role.WORKER, "UPDATE session.unlock_check SET state = 'PASSED'");
        for (String table : List.of("vault_session", "unlock_check")) {
            assertRefused(Role.LOGCLEAN, "SELECT id FROM session." + table);
        }
    }

    /** So no session moves to another vault, and none lasts longer than its total end. */
    @Test
    void theAppChangesOnlyTheTimesTheStateAndTheKey() throws SQLException {
        assertEquals(
                List.of(
                        List.of("unlock_check.ended_at"),
                        List.of("unlock_check.expires_at"),
                        List.of("unlock_check.state"),
                        List.of("vault_session.epoch"),
                        List.of("vault_session.idle_ends_at"),
                        List.of("vault_session.last_active_at"),
                        List.of("vault_session.locked_vault_key")),
                TestSql.rows(Role.APP, CHANGEABLE));
        for (String column : List.of("vault_id", "sub", "sid", "total_ends_at")) {
            assertRefused(
                    Role.APP, USER + "UPDATE session.vault_session SET %s = %<s".formatted(column));
        }
        for (String column : List.of("vault_id", "sub", "sid", "purpose", "method_id")) {
            assertRefused(
                    Role.APP, USER + "UPDATE session.unlock_check SET %s = %<s".formatted(column));
        }
        run(Role.APP, USER + "UPDATE session.vault_session SET last_active_at = now()");
    }

    @Test
    void theBackupHoldsNoRowOfTheSchema() throws SQLException {
        assertEquals("none", ask(Role.APP, IN_THE_BACKUP));
        assertEquals(
                "unlock_check",
                MigratedDatabase.whileChanged(
                        "ALTER TABLE session.unlock_check SET LOGGED",
                        "ALTER TABLE session.unlock_check SET UNLOGGED",
                        () -> ask(Role.APP, IN_THE_BACKUP)));
    }

    @Test
    void allRowsGoWithTheVault() throws SQLException {
        String deleteVault = "BEGIN; DELETE FROM vault.vault; ";

        assertEquals("2", ask(Role.APP, USER + COUNT));
        assertEquals("0", ask(Role.APP, USER + deleteVault + COUNT));
        assertEquals("2", ask(Role.APP, USER + COUNT));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "vault_session_pkey | sha256('TEST-first'), 'TEST', 'OTHER', now()",
                "vault_session_lookup_ck | '\\x01', 'TEST', 'OTHER', now()",
                "vault_session_sid_ck | sha256('TEST'), '', 'OTHER', now()",
                "vault_session_sid_ck | sha256('TEST'), repeat('a', 256), 'OTHER', now()",
                "vault_session_device_ck | sha256('TEST'), 'TEST', 'TEST', now()",
                "vault_session_times_ck"
                        + " | sha256('TEST'), 'TEST', 'OTHER', now() - interval '1 second'"
            })
    void aWrongSessionIsRefused(String constraint, String values) {
        assertConstraint(constraint, session(values));
    }

    /** The time of the end is there exactly when the check has ended. L08 counts by it. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "unlock_check_purpose_ck | 'TEST', 'STARTED', NULL",
                "unlock_check_state_ck | 'UNLOCK', 'TEST', now()",
                "unlock_check_end_ck | 'UNLOCK', 'STARTED', now()",
                "unlock_check_end_ck | 'UNLOCK', 'PASSED', now()",
                "unlock_check_end_ck | 'UNLOCK', 'USED', NULL",
                "unlock_check_end_ck | 'UNLOCK', 'FAILED', NULL",
                "unlock_check_end_ck | 'UNLOCK', 'EXPIRED', NULL"
            })
    void aWrongCheckIsRefused(String constraint, String values) {
        assertConstraint(constraint, check(values));
    }

    private static void assertConstraint(String constraint, String sql) {
        PSQLException error =
                assertThrows(PSQLException.class, () -> run(Role.APP, USER + sql), sql);
        assertEquals(constraint, error.getServerErrorMessage().getConstraint(), sql);
    }

    /** The values are lookup ID, login, device type and total end. The idle end is now. */
    private static String session(String values) {
        return "INSERT INTO session.vault_session (id, sub, vault_id, epoch, locked_vault_key,"
                + " idle_ends_at, lookup_id, sid, device_type, total_ends_at)"
                + " SELECT gen_random_uuid(), owner_sub, id, 1, '\\x01', now(), "
                + values
                + " FROM vault.vault";
    }

    /** The values are purpose, state and time of the end. */
    private static String check(String values) {
        return "INSERT INTO session.unlock_check"
                + " (id, sub, sid, vault_id, expires_at, purpose, state, ended_at)"
                + " SELECT gen_random_uuid(), owner_sub, 'TEST', id, now(), "
                + values
                + " FROM vault.vault";
    }
}
