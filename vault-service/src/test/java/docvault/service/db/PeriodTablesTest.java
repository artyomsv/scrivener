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
 * The tables of the periods and returns with raw SQL (docs/spec/02, sections 6.13 and 7.1).
 * RowRulesTest, WallAttackTest and WorkerRightsTest look at their policies and at the rights of the
 * worker.
 */
@Covers("NFR-12")
class PeriodTablesTest {

    private static final String USER = actAs("TEST-period-a");
    private static final String OTHER_USER = actAs("TEST-period-b");

    /** Each right on a whole table, and each right on a column, of somebody else than the owner. */
    private static final String RIGHTS =
            """
            WITH period_table AS (
              SELECT oid, relname, relowner, relacl FROM pg_class
               WHERE oid IN ('vault.period'::regclass, 'vault.filing'::regclass,
                             'vault.frozen_filing'::regclass)
            )
            SELECT concat_ws(' ', t.relname, pg_get_userbyid(a.grantee),
                             string_agg(a.privilege_type, ' ' ORDER BY a.privilege_type))
              FROM period_table t
             CROSS JOIN aclexplode(t.relacl) a
             WHERE a.grantee <> t.relowner
             GROUP BY t.relname, a.grantee
            UNION ALL
            SELECT concat_ws(' ', t.relname, pg_get_userbyid(a.grantee), a.privilege_type,
                             string_agg(c.attname::text, ' ' ORDER BY c.attname))
              FROM period_table t
              JOIN pg_attribute c ON c.attrelid = t.oid AND c.attacl IS NOT NULL
             CROSS JOIN aclexplode(c.attacl) a
             GROUP BY t.relname, a.grantee, a.privilege_type
             ORDER BY 1
            """;

    /** Periods, returns and frozen returns. */
    private static final String COUNTS =
            """
            SELECT concat_ws(' ', (SELECT count(*) FROM vault.period),
                             (SELECT count(*) FROM vault.filing),
                             (SELECT count(*) FROM vault.frozen_filing))
            """;

    /** Both users have one row in each table. */
    @BeforeAll
    static void addRows() throws SQLException {
        MigratedDatabase.prepare();
        for (String sub : List.of("TEST-period-a", "TEST-period-b")) {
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
                            + period("1, '\\x01'")
                            + ";"
                            + filing("1, '\\x01'")
                            + ";"
                            + frozenFiling("'\\x01'"));
        }
    }

    @AfterAll
    static void deleteAll() throws SQLException {
        for (String user : List.of(USER, OTHER_USER)) {
            run(Role.APP, user + "DELETE FROM vault.vault; DELETE FROM vault.app_user");
        }
    }

    @Test
    void onlyTheAppHasTheRightsThatItNeeds() throws SQLException {
        assertEquals(
                List.of(
                        List.of("filing docvault_app DELETE INSERT SELECT"),
                        List.of("filing docvault_app UPDATE locked_content updated_at version"),
                        List.of("frozen_filing docvault_app DELETE INSERT SELECT"),
                        List.of("frozen_filing docvault_app UPDATE locked_content"),
                        List.of("period docvault_app DELETE INSERT SELECT"),
                        List.of("period docvault_app UPDATE locked_content updated_at version")),
                TestSql.rows(Role.APP, RIGHTS));
    }

    /** No row moves to another parent, and a frozen copy keeps its time. */
    @Test
    void theOtherColumnsNeverChange() {
        for (String table : List.of("period", "filing", "frozen_filing")) {
            for (String column : List.of("id", "vault_id", "created_at")) {
                assertRefused(
                        Role.APP,
                        USER + "UPDATE vault.%s SET %s = %s".formatted(table, column, column));
            }
        }
        assertRefused(Role.APP, USER + "UPDATE vault.filing SET period_id = period_id");
        assertRefused(Role.APP, USER + "UPDATE vault.frozen_filing SET filing_id = filing_id");
    }

    /** T-ISO-04: raw SQL without a filter. The app may change this column, so the policy holds. */
    @ParameterizedTest
    @ValueSource(strings = {"period", "filing", "frozen_filing"})
    void aUserReachesOnlyTheOwnRow(String table) throws SQLException {
        String count = "SELECT count(*) FROM vault." + table;
        String ofOthers =
                " WHERE vault_id <> (SELECT id FROM vault.vault WHERE owner_sub = 'TEST-period-b')";
        String update =
                "WITH changed AS (UPDATE vault."
                        + table
                        + " SET locked_content = '\\x0102' RETURNING 1)"
                        + " SELECT count(*) FROM changed";

        assertEquals("1", ask(Role.APP, OTHER_USER + count));
        assertEquals("0", ask(Role.APP, OTHER_USER + count + ofOthers));
        assertEquals("0", ask(Role.APP, count));
        assertEquals("0", ask(Role.APP, actAs("") + count));
        assertEquals("1", ask(Role.APP, OTHER_USER + "BEGIN; " + update));
        assertEquals("0", ask(Role.APP, actAs("") + "BEGIN; " + update));
    }

    @Test
    void theOtherRolesSeeNothing() {
        for (String table : List.of("period", "filing", "frozen_filing")) {
            assertRefused(Role.WORKER, "SELECT id FROM vault." + table);
            assertRefused(Role.WORKER, "DELETE FROM vault." + table);
            assertRefused(Role.LOGCLEAN, "SELECT id FROM vault." + table);
        }
    }

    @Test
    void theReturnAndItsCopiesGoWithThePeriod() throws SQLException {
        assertEquals("1 1 1", ask(Role.APP, USER + COUNTS));
        assertEquals(
                "1 1 0", ask(Role.APP, USER + "BEGIN; DELETE FROM vault.frozen_filing; " + COUNTS));
        assertEquals("1 0 0", ask(Role.APP, USER + "BEGIN; DELETE FROM vault.filing; " + COUNTS));
        assertEquals("0 0 0", ask(Role.APP, USER + "BEGIN; DELETE FROM vault.period; " + COUNTS));
        assertEquals("0 0 0", ask(Role.APP, USER + "BEGIN; DELETE FROM vault.vault; " + COUNTS));
        assertEquals("1 1 1", ask(Role.APP, USER + COUNTS));
    }

    /** The own vault with a parent of the other user. The key of both tables has the vault. */
    @Test
    void aParentInAnotherVaultIsRefused() throws SQLException {
        String period = ask(Role.APP, OTHER_USER + "SELECT id FROM vault.period");
        String filing = ask(Role.APP, OTHER_USER + "SELECT id FROM vault.filing");

        assertConstraint(
                "filing_period_fk",
                "INSERT INTO vault.filing (id, vault_id, period_id, locked_content)"
                        + " SELECT gen_random_uuid(), id, '"
                        + period
                        + "', '\\x01' FROM vault.vault");
        assertConstraint(
                "frozen_filing_filing_fk",
                "INSERT INTO vault.frozen_filing (id, vault_id, filing_id, locked_content)"
                        + " SELECT gen_random_uuid(), id, '"
                        + filing
                        + "', '\\x01' FROM vault.vault");
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {"period_numbers_ck | 0, '\\x01'", "period_numbers_ck | 1, '\\x00'"})
    void aWrongPeriodIsRefused(String constraint, String values) {
        assertConstraint(constraint, period(values));
    }

    /** Each period has one return at most. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "filing_period_uq | 1, '\\x01'",
                "filing_numbers_ck | 0, '\\x01'",
                "filing_numbers_ck | 1, '\\x00'"
            })
    void aWrongReturnIsRefused(String constraint, String values) {
        assertConstraint(constraint, filing(values));
    }

    @Test
    void aFrozenCopyWithoutAFormatVersionIsRefused() {
        assertConstraint("frozen_filing_format_ck", frozenFiling("'\\x00'"));
    }

    private static void assertConstraint(String constraint, String sql) {
        PSQLException error =
                assertThrows(PSQLException.class, () -> run(Role.APP, USER + sql), sql);
        assertEquals(constraint, error.getServerErrorMessage().getConstraint(), sql);
    }

    /** The values are version and locked content. */
    private static String period(String values) {
        return "INSERT INTO vault.period (id, vault_id, version, locked_content)"
                + " SELECT gen_random_uuid(), id, "
                + values
                + " FROM vault.vault";
    }

    /** The values are version and locked content. */
    private static String filing(String values) {
        return "INSERT INTO vault.filing (id, vault_id, period_id, version, locked_content)"
                + " SELECT gen_random_uuid(), vault_id, id, "
                + values
                + " FROM vault.period";
    }

    /** The value is the locked content. */
    private static String frozenFiling(String value) {
        return "INSERT INTO vault.frozen_filing (id, vault_id, filing_id, locked_content)"
                + " SELECT gen_random_uuid(), vault_id, id, "
                + value
                + " FROM vault.filing";
    }
}
