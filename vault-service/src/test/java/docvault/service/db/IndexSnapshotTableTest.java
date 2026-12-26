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
 * The table vault.index_snapshot with raw SQL (docs/spec/02, sections 6.11 and 7.1). RowRulesTest,
 * WallAttackTest and WorkerRightsTest look at its policy and at the rights of the worker.
 */
@Covers("NFR-12")
class IndexSnapshotTableTest {

    private static final String USER = actAs("TEST-snapshot-a");
    private static final String OTHER_USER = actAs("TEST-snapshot-b");

    private static final String COUNT = "SELECT count(*) FROM vault.index_snapshot";

    /** Each right on the table, and each right on a column, of somebody else than the owner. */
    private static final String RIGHTS =
            """
            SELECT concat_ws(' ', pg_get_userbyid(a.grantee),
                             string_agg(a.privilege_type, ' ' ORDER BY a.privilege_type))
              FROM pg_class t CROSS JOIN aclexplode(t.relacl) a
             WHERE t.oid = 'vault.index_snapshot'::regclass AND a.grantee <> t.relowner
             GROUP BY a.grantee
            UNION ALL
            SELECT concat_ws(' ', pg_get_userbyid(a.grantee), a.privilege_type,
                             string_agg(c.attname::text, ' ' ORDER BY c.attname))
              FROM pg_attribute c CROSS JOIN aclexplode(c.attacl) a
             WHERE c.attrelid = 'vault.index_snapshot'::regclass
             GROUP BY a.grantee, a.privilege_type
             ORDER BY 1
            """;

    private static final String CHANGE =
            """
            WITH changed AS (
              UPDATE vault.index_snapshot SET version = version + 1, padded_bytes = 1 RETURNING 1)
            SELECT count(*) FROM changed
            """;

    private static final String DELETE =
            """
            WITH gone AS (DELETE FROM vault.index_snapshot RETURNING 1) SELECT count(*) FROM gone
            """;

    /** Both users have a snapshot. */
    @BeforeAll
    static void addRows() throws SQLException {
        MigratedDatabase.prepare();
        for (String sub : List.of("TEST-snapshot-a", "TEST-snapshot-b")) {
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
                            + snapshot("1, 0, '\\x01'"));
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
                        List.of("docvault_app DELETE INSERT SELECT"),
                        List.of(
                                "docvault_app UPDATE locked_content padded_bytes saved_at"
                                        + " version")),
                TestSql.rows(Role.APP, RIGHTS));
        assertRefused(Role.APP, USER + "UPDATE vault.index_snapshot SET vault_id = vault_id");
    }

    /** T-ISO-04: raw SQL without a filter, on columns that the app may write. */
    @Test
    void aUserReachesOnlyTheOwnRow() throws SQLException {
        String ofOthers =
                " WHERE vault_id <>"
                        + " (SELECT id FROM vault.vault WHERE owner_sub = 'TEST-snapshot-b')";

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

    /** Also not with the words that make a second row of one vault no fault. */
    @ParameterizedTest
    @ValueSource(strings = {"", " ON CONFLICT (vault_id) DO NOTHING"})
    void aSnapshotNeverGoesIntoAnotherVault(String end) throws SQLException {
        String vault = ask(Role.APP, OTHER_USER + "SELECT id FROM vault.vault");

        String insert =
                "INSERT INTO vault.index_snapshot (vault_id, padded_bytes, locked_content)"
                        + " VALUES ('"
                        + vault
                        + "', 0, '\\x01')";

        assertRefused(Role.APP, USER + insert + end);
    }

    @Test
    void theOtherRolesSeeNothing() {
        for (Role role : List.of(Role.WORKER, Role.LOGCLEAN)) {
            assertRefused(role, COUNT);
            assertRefused(role, "DELETE FROM vault.index_snapshot");
        }
    }

    @Test
    void theSnapshotGoesWithItsVault() throws SQLException {
        assertEquals("0", ask(Role.APP, USER + "BEGIN; DELETE FROM vault.vault; " + COUNT));
        assertEquals("1", ask(Role.APP, USER + COUNT));
    }

    /** The first values are right, but the vault has a snapshot. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "index_snapshot_pkey | 1, 0, '\\x01'",
                "index_snapshot_numbers_ck | 0, 0, '\\x01'",
                "index_snapshot_numbers_ck | 1, -1, '\\x01'",
                "index_snapshot_numbers_ck | 1, 0, '\\x00'"
            })
    void aWrongRowIsRefused(String constraint, String values) {
        PSQLException error =
                assertThrows(
                        PSQLException.class, () -> run(Role.APP, USER + snapshot(values)), values);
        assertEquals(constraint, error.getServerErrorMessage().getConstraint(), values);
    }

    /** The values are version, padded size and locked content. */
    private static String snapshot(String values) {
        return "INSERT INTO vault.index_snapshot (vault_id, version, padded_bytes, locked_content)"
                + " SELECT id, "
                + values
                + " FROM vault.vault";
    }
}
