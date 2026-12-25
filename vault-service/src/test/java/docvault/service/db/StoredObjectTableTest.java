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
 * The table vault.stored_object with raw SQL (docs/spec/02, sections 6.6 and 7). RowRulesTest,
 * WallAttackTest and WorkerRightsTest look at its policies and at each right of the worker.
 */
@Covers("NFR-12")
class StoredObjectTableTest {

    private static final String USER = actAs("TEST-file-a");
    private static final String OTHER_USER = actAs("TEST-file-b");

    private static final String COUNT = "SELECT count(*) FROM vault.stored_object";

    /** Each right on the whole table, and each right on a column, that the app has. */
    private static final String RIGHTS =
            """
            SELECT string_agg(a.privilege_type, ' ' ORDER BY a.privilege_type)
              FROM pg_class t CROSS JOIN aclexplode(t.relacl) a
             WHERE t.oid = 'vault.stored_object'::regclass
               AND a.grantee = 'docvault_app'::regrole
            UNION ALL
            SELECT string_agg(a.privilege_type || ' ' || c.attname, ', ' ORDER BY c.attname)
              FROM pg_attribute c CROSS JOIN aclexplode(c.attacl) a
             WHERE c.attrelid = 'vault.stored_object'::regclass
               AND a.grantee = 'docvault_app'::regrole
            """;

    private static final String CHANGE =
            """
            WITH changed AS (
              UPDATE vault.stored_object SET state = 'DELETE_PENDING', delete_after = now()
              RETURNING 1)
            SELECT count(*) FROM changed
            """;

    /** Both users have one file. */
    @BeforeAll
    static void addRows() throws SQLException {
        MigratedDatabase.prepare();
        for (String sub : List.of("TEST-file-a", "TEST-file-b")) {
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
                            + file("'upload', 'UPLOAD_FILE', 256, 1, 'WRITING', NULL, NULL"));
        }
    }

    @AfterAll
    static void deleteAll() throws SQLException {
        for (String user : List.of(USER, OTHER_USER)) {
            run(
                    Role.APP,
                    user
                            + "DELETE FROM vault.stored_object; DELETE FROM vault.vault;"
                            + " DELETE FROM vault.app_user");
        }
    }

    @Test
    void theAppHasOnlyTheRightsThatItNeeds() throws SQLException {
        assertEquals(
                List.of(
                        List.of("DELETE INSERT SELECT"),
                        List.of(
                                "UPDATE delete_after, UPDATE format_version, UPDATE object_name,"
                                        + " UPDATE state, UPDATE stored_at")),
                TestSql.rows(Role.APP, RIGHTS));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "id",
                "vault_id",
                "owner_type",
                "owner_id",
                "kind",
                "padded_bytes",
                "created_at"
            })
    void theOtherColumnsNeverChange(String column) {
        assertRefused(
                Role.APP,
                USER + "UPDATE vault.stored_object SET %1$s = %1$s".formatted(column));
    }

    /** T-ISO-04: raw SQL without a filter, on columns that the app may write. */
    @Test
    void aUserReachesOnlyTheOwnRow() throws SQLException {
        String ofOthers =
                " WHERE vault_id <> (SELECT id FROM vault.vault WHERE owner_sub = 'TEST-file-b')";
        String delete = "WITH gone AS (DELETE FROM vault.stored_object RETURNING 1)";

        assertEquals("1", ask(Role.APP, OTHER_USER + COUNT));
        assertEquals("0", ask(Role.APP, OTHER_USER + COUNT + ofOthers));
        assertEquals("1", ask(Role.APP, OTHER_USER + "BEGIN; " + CHANGE));
        assertEquals(
                "1", ask(Role.APP, OTHER_USER + "BEGIN; " + delete + "SELECT count(*) FROM gone"));
        for (String nobody : List.of("", actAs(""))) {
            assertEquals("0", ask(Role.APP, nobody + COUNT));
            assertEquals("0", ask(Role.APP, nobody + "BEGIN; " + CHANGE));
        }
    }

    /** The worker has no user, so it works also while the vaults are closed. */
    @Test
    void theWorkerReachesAllRowsAndNoKey() throws SQLException {
        String both =
                COUNT
                        + " WHERE vault_id IN (SELECT id FROM vault.vault"
                        + " WHERE owner_sub IN ('TEST-file-a', 'TEST-file-b'))";

        assertEquals("2", ask(Role.WORKER, both));
        for (String column : List.of("object_name", "vault_id", "owner_id", "format_version")) {
            assertRefused(
                    Role.WORKER,
                    "UPDATE vault.stored_object SET %1$s = %1$s".formatted(column));
        }
        assertRefused(Role.WORKER, "SELECT id FROM vault.data_key");
        assertRefused(Role.LOGCLEAN, COUNT);
    }

    /** Else nobody knows any more which files in S3 must go. */
    @Test
    void aVaultWithAFileStays() throws SQLException {
        assertConstraint("stored_object_vault_id_fkey", "DELETE FROM vault.vault");
        assertEquals("1", ask(Role.APP, USER + COUNT));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "kind_ck | 'document', 'UPLOAD_FILE', 1, 1, 'WRITING', NULL, NULL",
                "kind_ck | 'upload', 'PAGE_TEXT', 1, 1, 'WRITING', NULL, NULL",
                "kind_ck | 'upload', 'TEST', 1, 1, 'WRITING', NULL, NULL",
                "size_ck | 'upload', 'UPLOAD_FILE', 0, 1, 'WRITING', NULL, NULL",
                "state_ck | 'upload', 'UPLOAD_FILE', 1, 1, 'TEST', NULL, NULL",
                "stored_ck | 'upload', 'UPLOAD_FILE', 1, 1, 'STORED', NULL, NULL",
                "delete_ck | 'upload', 'UPLOAD_FILE', 1, 1, 'DELETE_PENDING', NULL, NULL",
                "delete_ck | 'upload', 'UPLOAD_FILE', 1, 1, 'STORED', now(), now()"
            })
    void aWrongRowIsRefused(String constraint, String values) {
        assertConstraint("stored_object_" + constraint, file(values));
    }

    /** The random name must not lead back to the record. */
    @Test
    void theNameInS3IsNeverTheIdAndNeverUsedTwice() {
        assertConstraint(
                "stored_object_names_ck", "UPDATE vault.stored_object SET object_name = id");
        assertConstraint(
                "stored_object_name_uq",
                "INSERT INTO vault.stored_object"
                        + " (id, vault_id, object_name, owner_type, owner_id, kind, padded_bytes)"
                        + " SELECT gen_random_uuid(), vault_id, object_name, owner_type, owner_id,"
                        + " kind, padded_bytes FROM vault.stored_object");
    }

    private static void assertConstraint(String constraint, String sql) {
        PSQLException error =
                assertThrows(PSQLException.class, () -> run(Role.APP, USER + sql), sql);
        assertEquals(constraint, error.getServerErrorMessage().getConstraint(), sql);
    }

    /** The values: owner type, kind, size, format version, state, time stored, time to delete. */
    private static String file(String values) {
        return "INSERT INTO vault.stored_object (id, vault_id, object_name, owner_id, owner_type,"
                + " kind, padded_bytes, format_version, state, stored_at, delete_after)"
                + " SELECT gen_random_uuid(), id, gen_random_uuid(), gen_random_uuid(), "
                + values
                + " FROM vault.vault";
    }
}
