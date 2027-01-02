package docvault.service.vault;

import static docvault.service.vault.AccountCall.answerOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.AllRows;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.PoolSettings;
import docvault.service.db.RestoredDatabase;
import docvault.service.db.StoredRow;
import docvault.service.deletion.AccountRound;
import docvault.service.deletion.RestoredPlan;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.MemoryList;
import docvault.service.storage.TestStorage;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.VaultClosingDao;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container.ExecResult;

/**
 * T-OPS-19: a backup is from the days of waiting, and the person cancelled the deletion after it.
 * The real round runs in the restored database, after deploy/ops/after-restore.sql.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("NFR-54")
class RestoredAccountTest {

    private static final String LOG = "SELECT action FROM audit.access_log ORDER BY id";

    private static final String STATE = "SELECT state FROM vault.app_user";

    private static final String SESSION = "SELECT s::text FROM session.vault_session s";

    /** The script empties the old answers. The lines of the log have other times and numbers. */
    private static final Set<String> COMPARED_ALONE =
            Set.of("vault.idempotency_key", "audit.access_log");

    private static UnlockUsers users;

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;
    @Inject AccountRound round;

    private TestFlag flag;
    private ClosingAccount account;
    private User user;
    private RestoredDatabase database;
    private OneConnection restored;

    @BeforeAll
    static void connect() {
        users = new UnlockUsers(TestUsers.withIdsOfKeycloak());
    }

    @AfterAll
    static void close() {
        users.close();
    }

    /** In the restored database the day has come. In the live one the deletion is cancelled. */
    @BeforeEach
    void restoreABackupFromBeforeTheCancel() throws Exception {
        flag = TestFlag.on(Features.ACCOUNT_DELETION);
        account = ClosingAccount.add(users, storage.deleted);
        user = account.user();
        AccountCall browser = AccountCall.withAFreshLogin(user.sub);
        answerOf(202, browser.delete());
        account.letPass(ClosingAccount.WAIT);
        database = RestoredDatabase.withRows("test_restore_closing");
        restored = database.connect();
        answerOf(200, browser.cancel());
    }

    @AfterEach
    void drop() throws Exception {
        flag.close();
        TestPlaces.free(vaults);
        if (restored != null) {
            restored.close();
        }
        if (database != null) {
            database.drop();
        }
    }

    @Test
    void theScriptLeavesWhatTheCancelOfThePersonLeaves() throws Exception {
        assertEquals(List.of("NEW PLANNED"), texts(ClosingAccount.TASK));

        runTheScript();

        assertEquals(
                "vault.app_user: 1 of 1 rows changed in updated_at;"
                        + " vault.deletion_task: 1 of 1 rows changed in finished_at",
                StoredRow.changes(rows(users.connection), rows(restored)));
        assertEquals(user.texts(LOG), texts(LOG));
        assertEquals("ACCOUNT_DELETION_CANCELLED", texts(LOG).getLast());
    }

    @Test
    void theRoundAfterTheScriptLeavesKeysAndSessions() throws Exception {
        runTheScript();
        copyANewSession();
        List<StoredRow> before = AllRows.of(restored, user.sub);
        assertEquals(List.of(ClosingAccount.KEPT), texts(ClosingAccount.KEYS));

        runARound();

        assertEquals(List.of("NEW CANCELLED"), texts(ClosingAccount.TASK));
        assertEquals(List.of(ClosingAccount.KEPT), texts(ClosingAccount.KEYS));
        assertEquals(1, texts(SESSION).size());
        assertEquals("", StoredRow.changes(before, AllRows.of(restored, user.sub)));
    }

    /**
     * The deletion can have run after the backup. Then its entry in the delete list becomes a new
     * task (docs/spec/02, section 14.3), and the one that was taken back is not in its way.
     */
    @Test
    void aNewTaskFromTheDeleteListStillDeletesTheAccount() throws Exception {
        runTheScript();
        copyANewSession();
        assertEquals(List.of("ACTIVE"), texts(STATE));
        RestoredPlan plan = new RestoredPlan(restored.of(() -> user.sub), new MemoryList());
        plan.addAccount(user.sub, UUID.randomUUID());
        plan.confirm();
        assertTrue(plan.settle());

        runARound();

        assertEquals(List.of("CLOSING"), texts(STATE));
        assertFalse(plan.isReady(), "a file is on its way");

        assertEquals(
                List.of("KEYS RUNNING", "NEW CANCELLED"),
                texts(ClosingAccount.TASK).stream().sorted().toList());
        assertEquals(List.of("0 0 0"), texts(ClosingAccount.KEYS));
        assertEquals(List.of(), texts(SESSION));
    }

    private void runTheScript() throws Exception {
        ExecResult result = database.runScript("-v", "ai_cost=0");
        assertEquals(0, result.getExitCode(), result.getStderr());
    }

    private void runARound() {
        VaultClosing closing = new VaultClosing(new VaultClosingDao());
        round.runIn(restored.of(() -> user.sub), user.sub, closing);
    }

    /** The person unlocks the vault. The restored database gets the row of this session too. */
    private void copyANewSession() throws Exception {
        assertEquals(200, user.unlock().statusCode());
        database.ask(
                "INSERT INTO session.vault_session SELECT (t.s).* FROM (SELECT '"
                        + user.texts(SESSION).getFirst()
                        + "'::session.vault_session AS s) AS t");
    }

    private List<String> texts(String sql) {
        return restored.asUser(user.sub, tx -> tx.list(sql, Binder.NONE, row -> row.getString(1)));
    }

    private List<StoredRow> rows(OneConnection connection) {
        return AllRows.of(connection, user.sub).stream()
                .filter(row -> !COMPARED_ALONE.contains(row.table()))
                .toList();
    }
}
