package docvault.service.db;

import static docvault.service.db.TestSql.actAs;
import static docvault.service.db.TestSql.ask;
import static docvault.service.db.TestSql.assertRefused;
import static docvault.service.db.TestSql.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.service.db.TestDatabase.Role;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.sql.SQLException;
import java.util.List;

/**
 * The rights on vault.vault with raw SQL, so without the filter of the DAO (part 02, section 7).
 */
class VaultTableTest {

    private static final String A = "TEST-table-a";
    private static final String B = "TEST-table-b";
    private static final String C = "TEST-table-c";
    private static final String VAULT_OF_A = "00000000-0000-4000-8000-00000000000a";
    private static final String VAULT_OF_B = "00000000-0000-4000-8000-00000000000b";
    private static final String NO_VAULT = "00000000-0000-4000-8000-00000000000c";

    private static final String COUNT = "SELECT count(*) FROM vault.vault";
    private static final String OWNERS =
            "SELECT string_agg(owner_sub, ' ' ORDER BY owner_sub) FROM vault.vault";

    @BeforeAll
    static void addTwoVaults() throws SQLException {
        MigratedDatabase.prepare();
        for (String user : List.of(A, B, C)) {
            run(
                    Role.APP,
                    actAs(user)
                            + "INSERT INTO vault.app_user (sub, log_user_id) VALUES ('"
                            + user
                            + "', gen_random_uuid())");
        }
        run(Role.APP, actAs(A) + insert(VAULT_OF_A, A));
        run(Role.APP, actAs(B) + insert(VAULT_OF_B, B));
    }

    @AfterAll
    static void deleteAll() throws SQLException {
        for (String user : List.of(A, B, C)) {
            run(Role.APP, actAs(user) + "DELETE FROM vault.vault; DELETE FROM vault.app_user");
        }
    }

    @Test
    void aUserSeesOnlyTheOwnVault() throws SQLException {
        assertEquals(A, ask(Role.APP, actAs(A) + OWNERS));
        assertEquals(B, ask(Role.APP, actAs(B) + OWNERS));
        assertEquals("0", ask(Role.APP, actAs(C) + COUNT));
        assertEquals("0", ask(Role.APP, COUNT));
        assertEquals("0", ask(Role.APP, actAs("") + COUNT));
    }

    @Test
    void aUserChangesOnlyTheOwnVault() throws SQLException {
        assertEquals("0", ask(Role.APP, actAs(B) + countOf("UPDATE vault.vault SET version = 2")));
        assertEquals("0", ask(Role.APP, actAs(B) + countOf("DELETE FROM vault.vault")));
        assertRefused(Role.APP, actAs(B) + "UPDATE vault.vault SET owner_sub = '" + A + "'");
        assertRefused(Role.APP, actAs(C) + insert(NO_VAULT, A));
        assertRefused(Role.APP, insert(NO_VAULT, C));

        assertEquals("1", ask(Role.APP, actAs(A) + "SELECT version FROM vault.vault"));
    }

    @Test
    void aSecondVaultOfAUserIsRefused() {
        assertFault("23505", actAs(A) + insert(NO_VAULT, A));
    }

    /** The filter of all tables with a vault_id. */
    @Test
    void onlyTheOwnerMayAccessAVault() throws SQLException {
        assertEquals("true", ask(Role.APP, actAs(A) + mayAccess(VAULT_OF_A)));
        for (String question :
                List.of(
                        actAs(B) + mayAccess(VAULT_OF_A),
                        actAs(A) + mayAccess(NO_VAULT),
                        actAs("") + mayAccess(VAULT_OF_A),
                        mayAccess(VAULT_OF_A))) {
            assertEquals("false", ask(Role.APP, question), question);
        }
    }

    @Test
    void theWorkerReadsOnlyTheIdAndTheOwnerOfEachVault() throws SQLException {
        String filter = " FROM vault.vault WHERE owner_sub LIKE 'TEST-table-%'";

        assertEquals("2", ask(Role.WORKER, "SELECT count(id)" + filter));
        for (String column : List.of("*", "state", "epoch", "locked_content")) {
            assertRefused(Role.WORKER, "SELECT " + column + filter);
        }
        assertRefused(Role.WORKER, insert(NO_VAULT, C));
        assertRefused(Role.WORKER, "UPDATE vault.vault SET version = 2");
        assertRefused(Role.WORKER, "DELETE FROM vault.vault");
        assertRefused(Role.LOGCLEAN, COUNT);
    }

    @Test
    void theTableHasExactlyTheRulesOfTheSpecification() throws SQLException {
        assertEquals(
                "true true",
                ask(
                        Role.APP,
                        "SELECT concat_ws(' ', relrowsecurity::text, relforcerowsecurity::text)"
                                + " FROM pg_class WHERE oid = 'vault.vault'::regclass"));
        assertEquals(
                "user_rows PERMISSIVE ALL {docvault_app},"
                        + "worker_rows PERMISSIVE ALL {docvault_worker}",
                ask(
                        Role.APP,
                        "SELECT string_agg(concat_ws(' ', policyname, permissive, cmd, roles), ','"
                                + " ORDER BY policyname) FROM pg_policies"
                                + " WHERE schemaname = 'vault' AND tablename = 'vault'"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "state = 'TEST'",
                "state = 'ACTIVE'",
                "version = 0",
                "epoch = 0",
                "method_list_check = '\\x00'"
            })
    void aWrongValueIsRefused(String change) {
        assertFault("23514", actAs(A) + "UPDATE vault.vault SET " + change);
    }

    private static void assertFault(String state, String sql) {
        SQLException error = assertThrows(SQLException.class, () -> run(Role.APP, sql), sql);
        assertEquals(state, error.getSQLState(), sql);
    }

    private static String mayAccess(String vault) {
        return "SELECT vault.may_access('" + vault + "')::text";
    }

    /** How many rows of A the statement reaches. */
    private static String countOf(String change) {
        String sql =
                "WITH changed AS (%s WHERE owner_sub = '%s' RETURNING 1)"
                        + " SELECT count(*) FROM changed";
        return sql.formatted(change, A);
    }

    private static String insert(String id, String owner) {
        return "INSERT INTO vault.vault (id, owner_sub) VALUES ('%s', '%s')".formatted(id, owner);
    }
}
