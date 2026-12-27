package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.WallRows.User;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * T-ISO-04 and T-ISO-06: the wall in the database alone. User B and nobody reach no row of user A,
 * and make no row with the vault of A. The tables come from the catalog.
 */
@Covers("NFR-12")
class WallAttackTest {

    private static final User A = User.named("TEST-wall-a");
    private static final User B = User.named("TEST-wall-b");

    private static final String INSERT =
            "INSERT INTO vault.test_planted (sub, vault_id) VALUES ('{sub}', '{vault}')";
    private static final String CREATE =
            "CREATE TABLE vault.test_planted (sub TEXT, vault_id UUID); "
                    + "GRANT SELECT, INSERT, UPDATE, DELETE ON vault.test_planted"
                    + " TO docvault_app; "
                    + A.fill(INSERT)
                    + "; "
                    + B.fill(INSERT)
                    + "; ";
    private static final String DROP = "DROP TABLE vault.test_planted";

    /** FORCE is not here, because T-ARC-10 looks for it. The app does not own the table. */
    private static final String ENABLE =
            "ALTER TABLE vault.test_planted ENABLE ROW LEVEL SECURITY; ";

    private static final String USER_ROWS =
            "CREATE POLICY user_rows ON vault.test_planted FOR ALL TO docvault_app"
                    + " USING (sub = current_setting('docvault.sub', true))"
                    + " WITH CHECK (sub = current_setting('docvault.sub', true)); ";

    private static final String OWN_VAULT =
            "CREATE POLICY own_vault ON vault.test_planted AS RESTRICTIVE FOR INSERT"
                    + " TO docvault_app WITH CHECK (vault.may_access(vault_id)); ";

    private static final String MORE_KEYS =
            "CREATE POLICY more ON vault.data_key FOR INSERT WITH CHECK (true); ";

    @BeforeAll
    static void addBothUsers() throws SQLException {
        MigratedDatabase.prepare();
        WallRows.add(A);
        WallRows.add(B);
    }

    @AfterAll
    static void removeBothUsers() throws Exception {
        WallRows.remove(A);
        WallRows.remove(B);
    }

    @Test
    void nobodyReachesARowOfAnotherUser() throws SQLException {
        assertTrue(
                WallRows.columns()
                        .keySet()
                        .containsAll(
                                List.of(
                                        "vault.unlock_method",
                                        "vault.data_key",
                                        "vault.old_vault_key",
                                        "vault.key_change",
                                        "vault.app_user",
                                        "vault.vault",
                                        "vault.stored_object",
                                        "vault.upload",
                                        "vault.document",
                                        "vault.value_set",
                                        "vault.index_snapshot",
                                        "vault.deletion_task",
                                        "vault.period",
                                        "vault.filing",
                                        "vault.frozen_filing",
                                        "session.vault_session",
                                        "session.unlock_check",
                                        "audit.access_log")));

        assertEquals(List.of(), WallAttack.faults(WallRows.INSERTS, A, B));
    }

    /**
     * The trigger for the epoch runs before the policy and refuses the vault of another user too.
     * So each of the two walls has to hold alone.
     */
    @Test
    void thePolicyHoldsAlsoWithoutTheTrigger() throws SQLException {
        assertEquals(List.of(), faultsWithoutTheTrigger(""));
        assertEquals(
                List.of(
                        "vault.data_key: INSERT as B gives 23505",
                        "vault.data_key: INSERT as an empty user gives 23505",
                        "vault.data_key: INSERT as nobody gives 23505"),
                faultsWithoutTheTrigger(MORE_KEYS));
    }

    /** A session and a check have a user and a vault. The trigger of a session is off here. */
    @Test
    void theVaultOfASessionIsAlsoCheckedByThePolicy() throws SQLException {
        assertEquals(List.of(), faultsOfSessions(""));
        assertEquals(
                List.of(
                        "session.unlock_check: INSERT with the vault of A as B gives 1",
                        "session.vault_session: INSERT with the vault of A as B gives 1"),
                faultsOfSessions(
                        "DROP POLICY own_vault ON session.unlock_check;"
                                + " DROP POLICY own_vault ON session.vault_session; "));
    }

    /** Its vault and target go to the delete list. After a restore the list would delete them. */
    @Test
    void theVaultOfADeletionIsAlsoCheckedByThePolicy() throws SQLException {
        String rule = " WITH CHECK (vault_id IS NULL OR vault.may_access(vault_id))";
        assertEquals(
                List.of("vault.deletion_task: INSERT with the vault of A as B gives 1"),
                MigratedDatabase.whileChanged(
                        "DROP POLICY own_vault ON vault.deletion_task",
                        "CREATE POLICY own_vault ON vault.deletion_task AS RESTRICTIVE FOR INSERT"
                                + " TO docvault_app"
                                + rule,
                        () -> WallAttack.faults(WallRows.INSERTS, A, B)));
    }

    @Test
    void theTriggerHoldsAlsoWithoutThePolicy() throws SQLException {
        assertEquals(
                List.of(),
                MigratedDatabase.whileChanged(
                        MORE_KEYS,
                        "DROP POLICY more ON vault.data_key",
                        () -> WallAttack.faults(WallRows.INSERTS, A, B)));
    }

    @Test
    void aTableWithoutPoliciesIsFound() throws SQLException {
        assertEquals(
                List.of(
                        "vault.test_planted: SELECT as B gives 2",
                        "vault.test_planted: UPDATE as B gives 2",
                        "vault.test_planted: DELETE as B gives 1",
                        "vault.test_planted: SELECT as an empty user gives 2",
                        "vault.test_planted: UPDATE as an empty user gives 2",
                        "vault.test_planted: DELETE as an empty user gives 2",
                        "vault.test_planted: SELECT as nobody gives 2",
                        "vault.test_planted: UPDATE as nobody gives 2",
                        "vault.test_planted: DELETE as nobody gives 2",
                        "vault.test_planted: INSERT as B gives 1",
                        "vault.test_planted: INSERT as an empty user gives 1",
                        "vault.test_planted: INSERT as nobody gives 1",
                        "vault.test_planted: INSERT with the vault of A as B gives 1"),
                faultsWith(""));
    }

    @Test
    void aRowWithTheVaultOfAnotherUserIsFound() throws SQLException {
        assertEquals(
                List.of("vault.test_planted: INSERT with the vault of A as B gives 1"),
                faultsWith(ENABLE + USER_ROWS));
        assertEquals(List.of(), faultsWith(ENABLE + USER_ROWS + OWN_VAULT));
    }

    /** Only the policy for UPDATE is wrong. A statement with WHERE would not see it. */
    @Test
    void aWrongPolicyForOneStatementIsFound() throws SQLException {
        assertEquals(
                List.of(
                        "vault.test_planted: UPDATE as B gives 2",
                        "vault.test_planted: UPDATE as an empty user gives 2",
                        "vault.test_planted: UPDATE as nobody gives 2"),
                faultsWith(
                        ENABLE
                                + USER_ROWS
                                + OWN_VAULT
                                + "CREATE POLICY more ON vault.test_planted FOR UPDATE"
                                + " USING (true) WITH CHECK (true); "));
    }

    /** The owner of a line is the random ID of the user, not the "sub". */
    @Test
    void aLineInTheLogOfAnotherUserIsFound() throws SQLException {
        assertEquals(
                List.of(
                        "audit.access_log: INSERT as B gives 1",
                        "audit.access_log: INSERT as an empty user gives 1",
                        "audit.access_log: INSERT as nobody gives 1"),
                MigratedDatabase.whileChanged(
                        "CREATE POLICY more ON audit.access_log FOR INSERT WITH CHECK (true)",
                        "DROP POLICY more ON audit.access_log",
                        () -> WallAttack.faults(WallRows.INSERTS, A, B)));
    }

    @Test
    void aNewTableNeedsARow() throws SQLException {
        assertEquals(
                List.of("vault.test_planted has no row in WallRows"),
                MigratedDatabase.whileChanged(
                        CREATE, DROP, () -> WallAttack.faults(WallRows.INSERTS, A, B)));
        Map<String, String> inserts = new HashMap<>(WallRows.INSERTS);
        inserts.put("vault.test_planted", "TEST");
        assertEquals(
                List.of("vault.test_planted has no column of its owner"),
                MigratedDatabase.whileChanged(
                        "CREATE TABLE vault.test_planted (id UUID)",
                        DROP,
                        () -> WallAttack.faults(inserts, A, B)));
    }

    private static List<String> faultsWithoutTheTrigger(String rules) throws SQLException {
        return MigratedDatabase.whileChanged(
                rules + "ALTER TABLE vault.data_key DISABLE TRIGGER data_key_epoch_tr",
                "DROP POLICY IF EXISTS more ON vault.data_key;"
                        + " ALTER TABLE vault.data_key ENABLE TRIGGER data_key_epoch_tr",
                () -> WallAttack.faults(WallRows.INSERTS, A, B));
    }

    private static List<String> faultsOfSessions(String rules) throws SQLException {
        return MigratedDatabase.whileChanged(
                rules + "ALTER TABLE session.vault_session DISABLE TRIGGER vault_session_epoch_tr",
                ownVault("session.unlock_check")
                        + ownVault("session.vault_session")
                        + "ALTER TABLE session.vault_session ENABLE TRIGGER vault_session_epoch_tr",
                () -> WallAttack.faults(WallRows.INSERTS, A, B));
    }

    /** The policy as the migration makes it. */
    private static String ownVault(String table) {
        return "DROP POLICY IF EXISTS own_vault ON "
                + table
                + "; "
                + OWN_VAULT.replace("vault.test_planted", table);
    }

    private static List<String> faultsWith(String rules) throws SQLException {
        Map<String, String> inserts = new HashMap<>(WallRows.INSERTS);
        inserts.put("vault.test_planted", INSERT);
        return MigratedDatabase.whileChanged(
                CREATE + rules, DROP, () -> WallAttack.faults(inserts, A, B));
    }
}
