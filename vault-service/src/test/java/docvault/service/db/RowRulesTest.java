package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.TestDatabase.Role;
import java.io.IOException;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-10: each table with rows of a user has both switches and exactly the policies of the
 * specification, and no role of the service can go around them.
 */
@Covers("NFR-12")
class RowRulesTest {

    private static final String PLANTED = "vault.test_planted";
    private static final String LOG = "audit.access_log";
    private static final String CREATE =
            "CREATE TABLE vault.test_planted (sub TEXT, vault_id UUID); ";
    private static final String ENABLE =
            "ALTER TABLE vault.test_planted ENABLE ROW LEVEL SECURITY; ";
    private static final String FORCE = "ALTER TABLE vault.test_planted FORCE ROW LEVEL SECURITY; ";
    private static final String DROP = "DROP TABLE vault.test_planted";

    private static final String USER_ROWS =
            "CREATE POLICY user_rows ON vault.test_planted FOR ALL TO docvault_app"
                    + " USING (vault.may_access(vault_id))"
                    + " WITH CHECK (vault.may_access(vault_id)); ";

    private static final String USER_ROWS_IN_CATALOG =
            "user_rows PERMISSIVE ALL {docvault_app} USING vault.may_access(vault_id)"
                    + " CHECK vault.may_access(vault_id)";

    /** TRUNCATE asks no policy, and the members of docvault_migrate can switch all of them off. */
    private static final String STRONG_ROLES =
            """
            SELECT rolname || ' can go around the policies'
              FROM pg_roles
             WHERE rolname IN ('docvault_app', 'docvault_worker', 'docvault_logclean')
               AND (rolsuper OR rolbypassrls OR pg_has_role(oid, 'docvault_migrate', 'MEMBER'))
             UNION ALL
            SELECT r.rolname || ' may TRUNCATE ' || n.nspname || '.' || c.relname
              FROM pg_class c
              JOIN pg_namespace n ON n.oid = c.relnamespace
             CROSS JOIN pg_roles r
             WHERE r.rolname IN ('docvault_app', 'docvault_worker', 'docvault_logclean')
               AND c.relkind IN ('r', 'p')
               AND n.nspname !~ '^(pg_|information_schema$|test_)'
               AND has_table_privilege(r.oid, c.oid, 'TRUNCATE')
             ORDER BY 1
            """;

    @BeforeAll
    static void migrate() {
        MigratedDatabase.prepare();
    }

    @Test
    void eachTableHasTheRulesOfTheSpecification() throws SQLException {
        List<String> names = Catalog.tables().stream().map(Catalog.Table::name).toList();

        assertTrue(
                names.containsAll(List.of("vault.app_user", "vault.vault", LOG)), names::toString);
        assertEquals(List.of(), faultsOfTheDatabase());
    }

    @Test
    void noRoleOfTheServiceCanGoAroundTheRules() throws Exception {
        assertEquals(List.of(), strongRoles());

        assertEquals(
                List.of(List.of("docvault_app may TRUNCATE vault.vault")),
                MigratedDatabase.whileChanged(
                        "GRANT TRUNCATE ON vault.vault TO docvault_app",
                        "REVOKE TRUNCATE ON vault.vault FROM docvault_app",
                        RowRulesTest::strongRoles));
        assertEquals(
                List.of(List.of("docvault_worker can go around the policies")),
                strongRolesWhile("BYPASSRLS", "NOBYPASSRLS"));
    }

    @Test
    void aMissingSwitchIsFound() throws SQLException {
        assertEquals(
                List.of(PLANTED + " has no FORCE ROW LEVEL SECURITY"),
                faults("V", ENABLE + USER_ROWS));
        assertEquals(
                List.of(PLANTED + " has no ENABLE ROW LEVEL SECURITY"),
                faults("V", FORCE + USER_ROWS));
        assertEquals(List.of(), faults("V", ENABLE + FORCE + USER_ROWS));
    }

    @Test
    void aMissingOrWrongPolicyIsFound() throws SQLException {
        String missing = PLANTED + " does not have the policy ";
        String wrong = PLANTED + " has the wrong policy ";
        String more = "CREATE POLICY more ON vault.test_planted USING (true); ";
        String readOnly = USER_ROWS.replace("FOR ALL", "FOR SELECT").replaceAll(" WITH.*;", ";");

        assertEquals(List.of(missing + USER_ROWS_IN_CATALOG), faults("V", ENABLE + FORCE));
        assertEquals(
                List.of(wrong + "more PERMISSIVE ALL {public} USING true CHECK -"),
                faults("V", ENABLE + FORCE + USER_ROWS + more));
        assertEquals(
                List.of(
                        missing + USER_ROWS_IN_CATALOG,
                        wrong
                                + "user_rows PERMISSIVE SELECT {docvault_app}"
                                + " USING vault.may_access(vault_id) CHECK -"),
                faults("V", ENABLE + FORCE + readOnly));
        assertEquals(
                List.of(
                        missing
                                + "worker_rows PERMISSIVE ALL {docvault_worker}"
                                + " USING true CHECK true"),
                faults("V+W", ENABLE + FORCE + USER_ROWS));
    }

    /** A row with a user and a vault. The rule of the vault is the wrong one for it. */
    @Test
    void aTableOfAUserNeedsItsOwnRules() throws SQLException {
        String rule = "(sub = current_setting('docvault.sub'::text, true))";

        assertEquals(
                List.of(
                        PLANTED
                                + " does not have the policy user_rows PERMISSIVE ALL"
                                + " {docvault_app} USING "
                                + rule
                                + " CHECK "
                                + rule,
                        PLANTED
                                + " does not have the policy own_vault RESTRICTIVE INSERT"
                                + " {docvault_app} USING - CHECK vault.may_access(vault_id)",
                        PLANTED + " has the wrong policy " + USER_ROWS_IN_CATALOG),
                faults("U", ENABLE + FORCE + USER_ROWS, Set.of(PLANTED)));
    }

    @Test
    void aWrongPolicyOfTheAccessLogIsFound() throws SQLException {
        assertEquals(
                List.of(
                        LOG
                                + " has the wrong policy more PERMISSIVE UPDATE {public} USING true"
                                + " CHECK -"),
                MigratedDatabase.whileChanged(
                        "CREATE POLICY more ON audit.access_log FOR UPDATE USING (true)",
                        "DROP POLICY more ON audit.access_log",
                        RowRulesTest::faultsOfTheDatabase));
        assertEquals(
                List.of(
                        LOG
                                + " does not have the policy old_rows PERMISSIVE ALL"
                                + " {docvault_logclean} USING (at < (now() - '1 year'::interval))"
                                + " CHECK -",
                        LOG
                                + " has the wrong policy old_rows PERMISSIVE ALL"
                                + " {docvault_logclean} USING (at < (now() - '1 mon'::interval))"
                                + " CHECK -"),
                MigratedDatabase.whileChanged(
                        "ALTER POLICY old_rows ON audit.access_log"
                                + " USING (at < now() - interval '1 month')",
                        "ALTER POLICY old_rows ON audit.access_log"
                                + " USING (at < now() - interval '12 months')",
                        RowRulesTest::faultsOfTheDatabase));
    }

    @Test
    void aTableThatTheSpecificationDoesNotKnowIsFound() throws SQLException {
        assertEquals(
                List.of(PLANTED + " is not in README, section 7"),
                MigratedDatabase.whileChanged(CREATE, DROP, RowRulesTest::faultsOfTheDatabase));
        assertEquals(List.of(PLANTED + " has the access P in a schema of users"), faults("P", ""));
        assertEquals(
                List.of(PLANTED + " has an access that this test does not know: U by TEST"),
                faults("U by TEST", ""));
    }

    @Test
    void aTableOfAnotherOwnerIsFound() {
        assertEquals(
                List.of("ops.test belongs to docvault_app"),
                RowRules.faults(
                        List.of(
                                new Catalog.Table(
                                        "ops.test", "docvault_app", false, false, List.of())),
                        Map.of("ops.test", "S"),
                        Set.of()));
    }

    private static List<String> faultsOfTheDatabase() throws SQLException {
        return RowRules.faults(Catalog.tables(), SpecLists.access(), SpecLists.vaultOnInsert());
    }

    private static List<String> faults(String access, String rules) throws SQLException {
        return faults(access, rules, Set.of());
    }

    /** The faults of the database with one more table. */
    private static List<String> faults(String access, String rules, Set<String> vaultOnInsert)
            throws SQLException {
        Map<String, String> all = new HashMap<>(SpecLists.access());
        all.put(PLANTED, access);
        return MigratedDatabase.whileChanged(
                CREATE + rules,
                DROP,
                () -> RowRules.faults(planted(Catalog.tables()), all, vaultOnInsert));
    }

    private static List<Catalog.Table> planted(List<Catalog.Table> tables) {
        return tables.stream().filter(table -> table.name().equals(PLANTED)).toList();
    }

    private static List<List<String>> strongRoles() throws SQLException {
        return TestSql.rows(Role.APP, STRONG_ROLES);
    }

    private static List<List<String>> strongRolesWhile(String change, String undo)
            throws IOException, InterruptedException, SQLException {
        TestDatabase database = TestDatabase.shared();
        database.asSuperuser("ALTER ROLE docvault_worker " + change);
        try {
            return strongRoles();
        } finally {
            database.asSuperuser("ALTER ROLE docvault_worker " + undo);
        }
    }
}
