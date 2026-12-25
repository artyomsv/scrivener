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
 * The tables of the unlock methods, data keys and key changes with raw SQL (docs/spec/02, sections
 * 6.2, 6.3 and 7.1). RowRulesTest, WallAttackTest and WorkerRightsTest look at their policies and
 * at the rights of the worker.
 */
@Covers("NFR-12")
class KeyTablesTest {

    private static final String USER = actAs("TEST-key-tables");

    /** Each right that somebody else than the owner has. */
    private static final String RIGHTS =
            """
            SELECT concat_ws(' ', c.relname, pg_get_userbyid(a.grantee),
                             string_agg(a.privilege_type, ' ' ORDER BY a.privilege_type))
              FROM pg_class c
             CROSS JOIN aclexplode(c.relacl) a
             WHERE c.oid IN ('vault.unlock_method'::regclass, 'vault.data_key'::regclass,
                             'vault.old_vault_key'::regclass, 'vault.key_change'::regclass)
               AND a.grantee <> c.relowner
             GROUP BY c.relname, a.grantee
             ORDER BY 1
            """;

    /** One row of each kind: a working and a new vault code, a key, and a running key change. */
    @BeforeAll
    static void addRows() throws SQLException {
        MigratedDatabase.prepare();
        run(
                Role.APP,
                USER
                        + "INSERT INTO vault.app_user (sub, log_user_id)"
                        + " VALUES ('TEST-key-tables', gen_random_uuid());"
                        + "INSERT INTO vault.vault (id, owner_sub)"
                        + " VALUES (gen_random_uuid(), 'TEST-key-tables');"
                        + method("'VAULT_CODE', 'ACTIVE', sha256('TEST'), 1, now()")
                        + ";"
                        + method("'VAULT_CODE', 'UNTESTED', NULL, NULL, NULL")
                        + ";"
                        + dataKey("'vault', 'content', 1, '\\x01'")
                        + ";"
                        + oldKey("1, 2")
                        + ";"
                        + keyChange("2, 'RELOCK', 'KEY_CHANGED', 0"));
    }

    @AfterAll
    static void deleteAll() throws SQLException {
        run(Role.APP, USER + "DELETE FROM vault.vault; DELETE FROM vault.app_user");
    }

    @Test
    void onlyTheAppHasTheRightsThatItNeeds() throws SQLException {
        assertEquals(
                List.of(
                        List.of("data_key docvault_app DELETE INSERT SELECT UPDATE"),
                        List.of("key_change docvault_app INSERT SELECT UPDATE"),
                        List.of("old_vault_key docvault_app DELETE INSERT SELECT"),
                        List.of("unlock_method docvault_app DELETE INSERT SELECT UPDATE")),
                TestSql.rows(Role.APP, RIGHTS));
        assertRefused(Role.APP, USER + "UPDATE vault.old_vault_key SET locked_key = '\\x02'");
        assertRefused(Role.APP, USER + "DELETE FROM vault.key_change");
        for (String table : List.of("unlock_method", "data_key", "old_vault_key", "key_change")) {
            assertRefused(Role.WORKER, "SELECT vault_id FROM vault." + table);
            assertRefused(Role.LOGCLEAN, "SELECT vault_id FROM vault." + table);
        }
    }

    @Test
    void nobodyMayCallTheFunctionOfTheTrigger() throws SQLException {
        for (String role : List.of("docvault_app", "docvault_worker", "docvault_logclean")) {
            assertEquals(
                    "false",
                    ask(
                            Role.APP,
                            "SELECT has_function_privilege('"
                                    + role
                                    + "', 'vault.refuse_old_epoch()', 'EXECUTE')::text"));
        }
    }

    /**
     * The app has no right to delete a key change, but it goes with its vault. The foreign keys
     * refuse a row without a vault, so the end of the statement is the proof.
     */
    @Test
    void allRowsGoWithTheVault() throws SQLException {
        String count =
                "SELECT (SELECT count(*) FROM vault.unlock_method)"
                        + " + (SELECT count(*) FROM vault.data_key)"
                        + " + (SELECT count(*) FROM vault.old_vault_key)"
                        + " + (SELECT count(*) FROM vault.key_change)";
        String deleteVault = "BEGIN; DELETE FROM vault.vault; SELECT count(*) FROM vault.vault";

        assertEquals("5", ask(Role.APP, USER + count));
        assertEquals("0", ask(Role.APP, USER + deleteVault));
        assertEquals("5", ask(Role.APP, USER + count));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "unlock_method_one_active_uq | 'VAULT_CODE', 'ACTIVE', sha256('TEST'), 1, now()",
                "unlock_method_one_new_uq | 'VAULT_CODE', 'ENROLLED', sha256('TEST'), 1, NULL",
                "unlock_method_kind_ck | 'TEST', 'UNTESTED', NULL, NULL, NULL",
                "unlock_method_state_ck | 'RECOVERY_KEY', 'TEST', sha256('TEST'), 1, NULL",
                "unlock_method_sealed_ck | 'RECOVERY_KEY', 'ENROLLED', NULL, 1, NULL",
                "unlock_method_sealed_ck | 'RECOVERY_KEY', 'UNTESTED', sha256('TEST'), 1, NULL",
                "unlock_method_sizes_ck | 'RECOVERY_KEY', 'ENROLLED', '\\x01', 1, NULL",
                "unlock_method_tested_ck | 'RECOVERY_KEY', 'ACTIVE', sha256('TEST'), 1, NULL",
                "unlock_method_tested_ck | 'RECOVERY_KEY', 'ENROLLED', sha256('TEST'), 1, now()"
            })
    void aWrongMethodIsRefused(String constraint, String values) {
        assertConstraint(constraint, method(values));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "data_key_record_uq | 'vault', 'content', 1, '\\x01'",
                "data_key_type_ck | 'test', 'content', 1, '\\x01'",
                "data_key_part_ck | 'vault', 'test', 1, '\\x01'",
                "data_key_version_ck | 'vault', 'content', 0, '\\x01'",
                "data_key_format_ck | 'vault', 'content', 2, '\\x00'"
            })
    void aWrongDataKeyIsRefused(String constraint, String values) {
        assertConstraint(constraint, dataKey(values));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "key_change_one_running_uq | 3, 'RELOCK', 'KEY_CHANGED', 0",
                "key_change_kind_ck | 3, 'TEST', 'KEY_CHANGED', 0",
                "key_change_state_ck | 3, 'RELOCK', 'TEST', 0",
                "key_change_only_ck | 3, 'RELOCK', 'REENCRYPTING', 0",
                "key_change_rows_ck | 3, 'RELOCK', 'KEY_CHANGED', -1",
                "key_change_done_ck | 3, 'RELOCK', 'DONE', 0"
            })
    void aWrongKeyChangeIsRefused(String constraint, String values) {
        assertConstraint(constraint, keyChange(values));
    }

    @Test
    void aWrongOldKeyIsRefused() {
        assertConstraint("old_vault_key_pk", oldKey("1, 2"));
        assertConstraint("old_vault_key_epoch_ck", oldKey("2, 4"));
        assertConstraint("old_vault_key_epoch_ck", oldKey("0, 1"));
    }

    private static void assertConstraint(String constraint, String sql) {
        PSQLException error =
                assertThrows(PSQLException.class, () -> run(Role.APP, USER + sql), sql);
        assertEquals(constraint, error.getServerErrorMessage().getConstraint(), sql);
    }

    /** The values are kind, state, public key, epoch and time of the test. */
    private static String method(String values) {
        return "INSERT INTO vault.unlock_method (id, vault_id, sealed_vault_key, kind, state,"
                + " public_key, epoch, tested_at) SELECT gen_random_uuid(), id,"
                + (values.contains("NULL, NULL, NULL") ? " NULL::bytea, " : " '\\x01'::bytea, ")
                + values
                + " FROM vault.vault";
    }

    /** The values are record type, part, version and locked key. */
    private static String dataKey(String values) {
        return "INSERT INTO vault.data_key (id, vault_id, record_id, epoch, record_type, part,"
                + " version, locked_key) SELECT gen_random_uuid(), id, id, 1, "
                + values
                + " FROM vault.vault";
    }

    private static String oldKey(String epochs) {
        return "INSERT INTO vault.old_vault_key (vault_id, locked_key, old_epoch, new_epoch)"
                + " SELECT id, '\\x01', "
                + epochs
                + " FROM vault.vault";
    }

    /** The values are the new epoch, kind, state and number of rows. */
    private static String keyChange(String values) {
        return "INSERT INTO vault.key_change (vault_id, new_epoch, kind, state, total_rows)"
                + " SELECT id, "
                + values
                + " FROM vault.vault";
    }
}
