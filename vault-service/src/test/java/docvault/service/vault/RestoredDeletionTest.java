package docvault.service.vault;

import static docvault.service.vault.AccountCall.answerOf;
import static docvault.service.vault.VaultCall.made;
import static docvault.service.vault.VaultCall.postBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.db.AllRows;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.PoolSettings;
import docvault.service.db.RestoredDatabase;
import docvault.service.db.UserRows;
import docvault.service.deletion.AccountRound;
import docvault.service.deletion.DeletionRound;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.web.TestClock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * An account was deleted after the backup, or while it was made (docs/spec/02, sections 14.2 and
 * 14.3). The command that reads the delete list does not exist yet, so a test makes its task.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-16", "NFR-54"})
class RestoredDeletionTest {

    private static final Duration WAIT = Duration.ofMinutes(10);

    private static final String LOG_ID = "SELECT log_user_id::text FROM vault.app_user";

    private static final String VAULT = "SELECT id::text FROM vault.vault";

    private static UnlockUsers users;

    private final AtomicInteger asked = new AtomicInteger();

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;
    @Inject AccountRound round;
    @Inject TestClock clock;

    private TestFlag flag;
    private RestoredDatabase database;
    private OneConnection restored;

    @BeforeAll
    static void connect() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @BeforeEach
    void turnTheFlagOn() {
        flag = TestFlag.on(Features.ACCOUNT_DELETION);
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
    void theEntryFindsAUserWhoseVaultIsNewerThanTheBackup() throws Exception {
        String sub = users.users.add();
        TestBrowser browser = VaultCall.logIn(sub);
        browser.me();
        restoreABackupOfNow();
        made(postBy(browser, "{}"));

        assertTheEntryFindsTheAccount(deleteTheAccount(sub), List.of());
    }

    /** The new start of the set-up makes a vault with a new ID. The backup has the old one. */
    @Test
    void theEntryFindsAUserWhoStartedTheSetUpAgainAfterTheBackup() throws Exception {
        UnlockUsers.User user = users.addWithNewVault();
        List<String> old = user.texts(VAULT);
        restoreABackupOfNow();
        made(postBy(user.browser.browser(), "{\"restart\": true}"));

        assertTheEntryFindsTheAccount(deleteTheAccount(user.sub), old);
    }

    /** The backup is from the middle of the deletion. Keycloak is asked at ROWS, and not later. */
    @ParameterizedTest
    @CsvSource({"ROWS, 1", "LOGIN, 0"})
    void aTaskInTheBackupGoesOn(String step, int questions) throws Exception {
        String sub = users.addWithNewVault().sub;
        String logId = texts(users.connection, sub, LOG_ID).getFirst();
        ask(sub);
        if (step.equals("ROWS")) {
            round.run(sub);
        } else {
            round.runToTheEnd(sub, () -> {});
        }
        restoreABackupOfNow();
        assertEquals(List.of(step + " RUNNING"), texts(restored, sub, ClosingAccount.TASK));

        runToTheEnd(sub);

        assertEquals(questions, asked.get());
        assertEquals("1", deletedLinesOf(logId));
    }

    /** In the live database, until no row names the user. Gives the entry in the delete list. */
    private JsonObject deleteTheAccount(String sub) throws Exception {
        ask(sub);
        UUID task =
                UUID.fromString(texts(users.connection, sub, ClosingAccount.TASK_ID).getFirst());
        round.runToTheEnd(sub, () -> {});
        round.runToTheEnd(sub, () -> {});
        clock.skip(WAIT);
        round.runToTheEnd(sub, () -> {});
        assertEquals(Set.of(), UserRows.tablesWith(sub));
        return new JsonObject(storage.deleted.entries.get(task));
    }

    private static void ask(String sub) throws Exception {
        answerOf(202, AccountCall.withAFreshLogin(sub).delete());
        users.connection.asUser(sub, tx -> DeletionRound.letPass(tx, ClosingAccount.WAIT));
    }

    private void restoreABackupOfNow() throws Exception {
        database = RestoredDatabase.withRows("test_restore_deletion");
        restored = database.connect();
    }

    private void assertTheEntryFindsTheAccount(JsonObject entry, List<String> vaultsInTheBackup)
            throws Exception {
        String vault = entry.getString("vaultId");
        assertEquals(
                "0",
                database.ask("SELECT count(*) FROM vault.vault WHERE id = '%s'".formatted(vault)),
                "the backup is older");
        String sub = entry.getString("sub");
        assertNotNull(sub, "only the user ID finds the account");
        assertEquals(1, texts(restored, sub, LOG_ID).size());
        assertEquals(vaultsInTheBackup, texts(restored, sub, VAULT));

        planFromTheEntry(sub);
        runToTheEnd(sub);

        assertEquals(1, asked.get());
    }

    /** What the command does with an entry of this user (docs/spec/02, section 14.3). */
    private void planFromTheEntry(String sub) throws Exception {
        database.ask(
                """
                UPDATE vault.app_user SET state = 'CLOSING' WHERE sub = '%1$s';
                INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, state)
                SELECT gen_random_uuid(), u.sub, v.id, 'ACCOUNT', 'RUNNING'
                  FROM vault.app_user u LEFT JOIN vault.vault v ON v.owner_sub = u.sub
                 WHERE u.sub = '%1$s'
                """
                        .formatted(sub));
    }

    private String deletedLinesOf(String logId) throws Exception {
        return database.ask(
                """
                SELECT count(*) FROM audit.access_log
                 WHERE action = 'ACCOUNT_DELETED' AND log_user_id = '%s'
                """
                        .formatted(logId));
    }

    /** The service works in the restored database, with an empty memory. */
    private void runToTheEnd(String sub) {
        Runnable rounds = round.roundsIn(restored.of(() -> sub), sub, asked::incrementAndGet);
        rounds.run();
        rounds.run();
        assertEquals(List.of("LOGIN RUNNING"), texts(restored, sub, ClosingAccount.TASK));
        assertEquals(List.of(), texts(restored, sub, LOG_ID));
        clock.skip(WAIT);

        rounds.run();

        assertEquals(List.of(), AllRows.of(restored, sub));
    }

    private static List<String> texts(OneConnection connection, String sub, String sql) {
        return connection.asUser(sub, tx -> tx.list(sql, Binder.NONE, row -> row.getString(1)));
    }
}
