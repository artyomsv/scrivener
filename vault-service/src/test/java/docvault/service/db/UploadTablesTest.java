package docvault.service.db;

import static docvault.service.db.TestSql.actAs;
import static docvault.service.db.TestSql.ask;
import static docvault.service.db.TestSql.assertRefused;
import static docvault.service.db.TestSql.run;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
 * The tables of the uploads and documents with raw SQL (docs/spec/02, sections 6.7 and 7.1).
 * RowRulesTest, WallAttackTest and WorkerRightsTest look at their policies and at the rights of the
 * worker.
 */
@Covers("NFR-12")
class UploadTablesTest {

    private static final String USER = actAs("TEST-upload-a");
    private static final String OTHER_USER = actAs("TEST-upload-b");

    /** Each right on a whole table, and each right on a column, of somebody else than the owner. */
    private static final String RIGHTS =
            """
            WITH upload_table AS (
              SELECT oid, relname, relowner, relacl FROM pg_class
               WHERE oid IN ('vault.upload'::regclass, 'vault.document'::regclass)
            )
            SELECT concat_ws(' ', t.relname, pg_get_userbyid(a.grantee),
                             string_agg(a.privilege_type, ' ' ORDER BY a.privilege_type))
              FROM upload_table t
             CROSS JOIN aclexplode(t.relacl) a
             WHERE a.grantee <> t.relowner
             GROUP BY t.relname, a.grantee
            UNION ALL
            SELECT concat_ws(' ', t.relname, pg_get_userbyid(a.grantee), a.privilege_type,
                             string_agg(c.attname::text, ' ' ORDER BY c.attname))
              FROM upload_table t
              JOIN pg_attribute c ON c.attrelid = t.oid AND c.attacl IS NOT NULL
             CROSS JOIN aclexplode(c.attacl) a
             GROUP BY t.relname, a.grantee, a.privilege_type
             ORDER BY 1
            """;

    /** Uploads and documents. */
    private static final String COUNTS =
            """
            SELECT concat_ws(' ', (SELECT count(*) FROM vault.upload),
                             (SELECT count(*) FROM vault.document))
            """;

    /** The test tables are small, so PostgreSQL would read them as a whole. */
    private static final String PLAN =
            "SET enable_seqscan = off; SET enable_bitmapscan = off; EXPLAIN (FORMAT JSON) ";

    private static final String SOME_ID = "'00000000-0000-4000-8000-000000000001'";
    private static final String SOME_VAULT = " WHERE vault_id = " + SOME_ID;

    /** Both users have one row in each table. */
    @BeforeAll
    static void addRows() throws SQLException {
        MigratedDatabase.prepare();
        for (String sub : List.of("TEST-upload-a", "TEST-upload-b")) {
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
                            + upload("1, '\\x01'")
                            + ";"
                            + document("1, '\\x01'"));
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
                        List.of("document docvault_app DELETE INSERT SELECT"),
                        List.of("document docvault_app UPDATE locked_content updated_at version"),
                        List.of("upload docvault_app DELETE INSERT SELECT"),
                        List.of("upload docvault_app UPDATE locked_content updated_at version")),
                TestSql.rows(Role.APP, RIGHTS));
    }

    /** No row moves to another vault or upload. */
    @Test
    void theOtherColumnsNeverChange() {
        for (String table : List.of("upload", "document")) {
            for (String column : List.of("id", "vault_id", "created_at")) {
                assertRefused(
                        Role.APP,
                        USER + "UPDATE vault.%s SET %s = %s".formatted(table, column, column));
            }
        }
        assertRefused(Role.APP, USER + "UPDATE vault.document SET upload_id = upload_id");
    }

    /** T-ISO-04: raw SQL without a filter. The app may change this column, so the policy holds. */
    @ParameterizedTest
    @ValueSource(strings = {"upload", "document"})
    void aUserReachesOnlyTheOwnRow(String table) throws SQLException {
        String count = "SELECT count(*) FROM vault." + table;
        String ofOthers =
                " WHERE vault_id <> (SELECT id FROM vault.vault WHERE owner_sub = 'TEST-upload-b')";
        String update =
                "WITH changed AS (UPDATE vault."
                        + table
                        + " SET locked_content = '\\x0102' RETURNING 1)"
                        + " SELECT count(*) FROM changed";
        String delete =
                "WITH gone AS (DELETE FROM vault."
                        + table
                        + " RETURNING 1) SELECT count(*) FROM gone";

        assertEquals("1", ask(Role.APP, OTHER_USER + count));
        assertEquals("0", ask(Role.APP, OTHER_USER + count + ofOthers));
        assertEquals("1", ask(Role.APP, OTHER_USER + "BEGIN; " + update));
        assertEquals("1", ask(Role.APP, OTHER_USER + "BEGIN; " + delete));
        for (String nobody : List.of("", actAs(""))) {
            assertEquals("0", ask(Role.APP, nobody + count));
            assertEquals("0", ask(Role.APP, nobody + "BEGIN; " + update));
            assertEquals("0", ask(Role.APP, nobody + "BEGIN; " + delete));
        }
    }

    @Test
    void theOtherRolesSeeNothing() {
        for (String table : List.of("upload", "document")) {
            assertRefused(Role.WORKER, "SELECT id FROM vault." + table);
            assertRefused(Role.WORKER, "DELETE FROM vault." + table);
            assertRefused(Role.LOGCLEAN, "SELECT id FROM vault." + table);
        }
    }

    @Test
    void theDocumentsGoWithTheirUpload() throws SQLException {
        assertEquals("1 1", ask(Role.APP, USER + COUNTS));
        assertEquals("1 0", ask(Role.APP, USER + "BEGIN; DELETE FROM vault.document; " + COUNTS));
        assertEquals("0 0", ask(Role.APP, USER + "BEGIN; DELETE FROM vault.upload; " + COUNTS));
        assertEquals("0 0", ask(Role.APP, USER + "BEGIN; DELETE FROM vault.vault; " + COUNTS));
        assertEquals("1 1", ask(Role.APP, USER + COUNTS));
    }

    /**
     * The policy lets this row in, because its vault is the own one. Only the foreign key sees that
     * the upload is in the vault of the other user.
     */
    @Test
    void aDocumentNeverNamesAnUploadOfAnotherVault() throws SQLException {
        String own = ask(Role.APP, USER + "SELECT id FROM vault.upload");
        String ofOther = ask(Role.APP, OTHER_USER + "SELECT id FROM vault.upload");
        String insert =
                "INSERT INTO vault.document (id, vault_id, upload_id, locked_content)"
                        + " SELECT gen_random_uuid(), id, '%s', '\\x01' FROM vault.vault";

        assertConstraint("document_upload_fk", insert.formatted(ofOther));
        assertEquals(
                "1 2", ask(Role.APP, USER + "BEGIN; " + insert.formatted(own) + "; " + COUNTS));
    }

    /** The other way round: the own upload, and the vault of the other user. */
    @Test
    void aDocumentNeverGoesIntoAnotherVault() throws SQLException {
        String upload = ask(Role.APP, USER + "SELECT id FROM vault.upload");
        String vault = ask(Role.APP, OTHER_USER + "SELECT id FROM vault.vault");

        String insert =
                "INSERT INTO vault.document (id, vault_id, upload_id, locked_content)"
                        + " VALUES (gen_random_uuid(), '"
                        + vault
                        + "', '"
                        + upload
                        + "', '\\x01')";

        assertRefused(Role.APP, USER + insert);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {"version_ck | 0, '\\x01'", "format_ck | 1, '\\x00'"})
    void aWrongRowIsRefused(String constraint, String values) {
        assertConstraint("upload_" + constraint, upload(values));
        assertConstraint("document_" + constraint, document(values));
    }

    /** Statement 13.3. The policy asks another table and must not hide the condition. */
    @Test
    void anUpdateWithAVersionUsesThePrimaryKey() throws SQLException {
        String update =
                "UPDATE vault.document SET version = version + 1, locked_content = '\\x01'"
                        + SOME_VAULT
                        + " AND version = 1 AND id = "
                        + SOME_ID;

        assertIndex("document_pk", "(id = ", ask(Role.APP, USER + PLAN + update));
    }

    @Test
    void theListOfAnUploadUsesItsIndex() throws SQLException {
        String select =
                "SELECT id FROM vault.document" + SOME_VAULT + " AND upload_id = " + SOME_ID;

        assertIndex("document_upload_ix", "(upload_id = ", ask(Role.APP, USER + PLAN + select));
    }

    /** An index that is only read from start to end has no condition. */
    private static void assertIndex(String index, String condition, String plan) {
        String used =
                plan.lines()
                        .map(String::strip)
                        .filter(line -> line.startsWith("\"Index Cond\""))
                        .findFirst()
                        .orElse("");
        assertTrue(plan.contains("\"Index Name\": \"" + index + "\""), plan);
        assertTrue(used.contains("(vault_id = ") && used.contains(condition), plan);
    }

    private static void assertConstraint(String constraint, String sql) {
        PSQLException error =
                assertThrows(PSQLException.class, () -> run(Role.APP, USER + sql), sql);
        assertEquals(constraint, error.getServerErrorMessage().getConstraint(), sql);
    }

    /** The values are version and locked content. */
    private static String upload(String values) {
        return "INSERT INTO vault.upload (id, vault_id, version, locked_content)"
                + " SELECT gen_random_uuid(), id, "
                + values
                + " FROM vault.vault";
    }

    /** The values are version and locked content. */
    private static String document(String values) {
        return "INSERT INTO vault.document (id, vault_id, upload_id, version, locked_content)"
                + " SELECT gen_random_uuid(), vault_id, id, "
                + values
                + " FROM vault.upload";
    }
}
