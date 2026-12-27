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
 * The table of the values with raw SQL (docs/spec/02, sections 6.11 and 7.1). RowRulesTest,
 * WallAttackTest and WorkerRightsTest look at its policy and at the rights of the worker.
 */
@Covers("NFR-12")
class ValueSetTableTest {

    private static final String USER = actAs("TEST-values-a");
    private static final String OTHER_USER = actAs("TEST-values-b");
    private static final String COUNT = "SELECT count(*) FROM vault.value_set";

    /** Each right on the whole table or on one column of somebody else than the owner. */
    private static final String RIGHTS =
            """
            SELECT concat_ws(' ', pg_get_userbyid(a.grantee),
                             string_agg(a.privilege_type, ' ' ORDER BY a.privilege_type))
              FROM pg_class t
             CROSS JOIN aclexplode(t.relacl) a
             WHERE t.oid = 'vault.value_set'::regclass AND a.grantee <> t.relowner
             GROUP BY a.grantee
            UNION ALL
            SELECT 'column ' || attname FROM pg_attribute
             WHERE attrelid = 'vault.value_set'::regclass AND attacl IS NOT NULL
            """;

    /** Both users have one document with one version of its values. */
    @BeforeAll
    static void addRows() throws SQLException {
        MigratedDatabase.prepare();
        for (String sub : List.of("TEST-values-a", "TEST-values-b")) {
            run(
                    Role.APP,
                    actAs(sub)
                            + """
                            INSERT INTO vault.app_user (sub, log_user_id)
                            VALUES ('%1$s', gen_random_uuid());
                            INSERT INTO vault.vault (id, owner_sub)
                            VALUES (gen_random_uuid(), '%1$s');
                            INSERT INTO vault.upload (id, vault_id, locked_content)
                            SELECT gen_random_uuid(), id, '\\x01' FROM vault.vault;
                            INSERT INTO vault.document (id, vault_id, upload_id, locked_content)
                            SELECT gen_random_uuid(), vault_id, id, '\\x01' FROM vault.upload;
                            """
                                    .formatted(sub)
                            + values("1, '\\x01'"));
        }
    }

    @AfterAll
    static void deleteAll() throws SQLException {
        for (String user : List.of(USER, OTHER_USER)) {
            run(Role.APP, user + "DELETE FROM vault.vault; DELETE FROM vault.app_user");
        }
    }

    /** No right to change a row: an old version stays as it is. */
    @Test
    void onlyTheAppHasTheRightsThatItNeeds() throws SQLException {
        assertEquals(
                List.of(List.of("docvault_app DELETE INSERT SELECT")),
                TestSql.rows(Role.APP, RIGHTS));
        assertRefused(Role.APP, USER + "UPDATE vault.value_set SET locked_content = '\\x01'");
        assertRefused(Role.WORKER, COUNT);
        assertRefused(Role.LOGCLEAN, COUNT);
    }

    /** T-ISO-04: raw SQL without a filter. */
    @Test
    void aUserReachesOnlyTheOwnRow() throws SQLException {
        String ofOthers =
                " WHERE vault_id <> (SELECT id FROM vault.vault WHERE owner_sub = 'TEST-values-b')";
        String delete =
                "WITH gone AS (DELETE FROM vault.value_set RETURNING 1) SELECT count(*) FROM gone";

        assertEquals("1", ask(Role.APP, OTHER_USER + COUNT));
        assertEquals("0", ask(Role.APP, OTHER_USER + COUNT + ofOthers));
        assertEquals("1", ask(Role.APP, OTHER_USER + "BEGIN; " + delete));
        for (String nobody : List.of("", actAs(""))) {
            assertEquals("0", ask(Role.APP, nobody + COUNT));
            assertEquals("0", ask(Role.APP, nobody + "BEGIN; " + delete));
        }
    }

    @Test
    void theValuesGoWithTheirDocument() throws SQLException {
        for (String table : List.of("document", "upload", "vault")) {
            String delete = "BEGIN; DELETE FROM vault.%s; ".formatted(table);
            assertEquals("0", ask(Role.APP, USER + delete + COUNT), table);
        }
        assertEquals("1", ask(Role.APP, USER + COUNT));
    }

    /** The policy lets this row in. Only the foreign key sees the vault of the document. */
    @Test
    void valuesNeverNameADocumentOfAnotherVault() throws SQLException {
        String ofOther = ask(Role.APP, OTHER_USER + "SELECT id FROM vault.document");

        assertConstraint(
                "document_fk",
                "INSERT INTO vault.value_set (id, vault_id, document_id, version, locked_content)"
                        + " SELECT gen_random_uuid(), id, '"
                        + ofOther
                        + "', 2, '\\x01' FROM vault.vault");
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "version_uq | 1, '\\x01'",
                "numbers_ck | 0, '\\x01'",
                "numbers_ck | 2, '\\x00'"
            })
    void aWrongRowIsRefused(String constraint, String row) {
        assertConstraint(constraint, values(row));
    }

    private static void assertConstraint(String constraint, String sql) {
        PSQLException error =
                assertThrows(PSQLException.class, () -> run(Role.APP, USER + sql), sql);
        assertEquals("value_set_" + constraint, error.getServerErrorMessage().getConstraint(), sql);
    }

    /** The values are version and locked content. */
    private static String values(String row) {
        return "INSERT INTO vault.value_set (id, vault_id, document_id, version, locked_content)"
                + " SELECT gen_random_uuid(), vault_id, id, "
                + row
                + " FROM vault.document";
    }
}
