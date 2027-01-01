package docvault.service.vault;

import static docvault.service.vault.AccountCall.answerOf;
import static docvault.service.vault.AccountCall.stateOf;
import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.deletion.AccountRound;
import docvault.service.deletion.DeletionRound;
import docvault.service.deletion.dao.AccountStepDao;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The steps LOCKED_OUT and KEYS of a deleted account, and its entry in the delete list. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-16", "NFR-55"})
class DeletedAccountKeysTest {

    /** Each value of the rows that a deletion could touch. */
    private static final String ALL =
            """
            SELECT md5(string_agg(t.line, ' ' ORDER BY t.line)) FROM (
              SELECT v::text AS line FROM vault.vault v
              UNION ALL SELECT u::text FROM vault.app_user u
              UNION ALL SELECT k::text FROM vault.data_key k
              UNION ALL SELECT o::text FROM vault.old_vault_key o
              UNION ALL SELECT m::text FROM vault.unlock_method m
              UNION ALL SELECT s.id::text FROM session.vault_session s) t
            """;

    private static UnlockUsers users;

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;
    @Inject AccountRound round;

    private TestFlag flag;
    private ClosingAccount account;
    private User user;

    @BeforeAll
    static void connect() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @BeforeEach
    void turnTheFlagOn() throws Exception {
        flag = TestFlag.on(Features.ACCOUNT_DELETION);
        account = ClosingAccount.add(users, storage.deleted);
        user = account.user();
    }

    @AfterEach
    void closeTheVaults() {
        flag.close();
        TestPlaces.free(vaults);
    }

    @Test
    void afterTheStepsNoKeyIsLeftAndTheEntryIsThere() throws Exception {
        AccountCall browser = AccountCall.withAnOpenVault(user);
        answerOf(202, browser.delete(browser.passed(CheckPurpose.DELETE_ACCOUNT)));
        assertEquals(List.of(ClosingAccount.KEPT), user.texts(ClosingAccount.KEYS));

        round.run(user.sub);

        account.assertKeysAreGone();
        assertEquals(List.of("CLOSING"), user.texts("SELECT state FROM vault.vault"));
        JsonObject entry = account.entry();
        assertEquals(Set.of("vaultId", "sub", "targetType", "at"), entry.fieldNames());
        assertEquals(user.sub, entry.getString("sub"));
        assertEquals(user.vault().id().value().toString(), entry.getString("vaultId"));
        assertEquals("ACCOUNT", entry.getString("targetType"));
        assertRefused(409, "account_closing", browser.browser().get("/api/vault"));
        assertRefused(409, "account_closing", user.browser.tryToStart(MethodKind.VAULT_CODE));
    }

    @Test
    void theVaultOfAnotherUserStaysAsItIs() throws Exception {
        User other = ClosingAccount.add(users, storage.deleted).user();
        AccountCall browser = AccountCall.withAnOpenVault(other);
        List<String> before = other.texts(ALL);
        account.askAndWait();

        round.run(user.sub);

        account.assertKeysAreGone();
        assertEquals(before, other.texts(ALL));
        assertEquals(200, browser.browser().get("/api/vault").statusCode());
    }

    /** Else a wrong row could take the keys of somebody else. The run stops before each step. */
    @Test
    void aTaskThatNamesTheVaultOfAnotherUserDoesNothing() throws Exception {
        User other = ClosingAccount.add(users, storage.deleted).user();
        List<String> before = other.texts(ALL);

        assertThrows(
                IllegalStateException.class, () -> round.runNaming(user.sub, other.vault().id()));

        assertEquals(before, other.texts(ALL));
        assertEquals(List.of(ClosingAccount.KEPT), user.texts(ClosingAccount.KEYS));
    }

    /** The same login makes no new vault and begins no new set-up while the task runs. */
    @Test
    void aVaultInTheSetUpClosesTooAndNoNewOneComes() throws Exception {
        User inSetUp = users.addWithNewVault();
        ClosingAccount closing =
                new ClosingAccount(users, inSetUp, storage.deleted).stayAtTheKeys();
        closing.askAndWait();

        round.run(inSetUp.sub);

        closing.assertKeysAreGone();
        VaultId vault = inSetUp.vault().id();
        for (String body : List.of("{}", "{\"restart\": true}")) {
            assertRefused(
                    409, "account_closing", VaultCall.postBy(inSetUp.browser.browser(), body));
        }
        assertEquals(vault, inSetUp.vault().id());
        assertEquals(List.of("CLOSING"), inSetUp.texts("SELECT state FROM vault.vault"));
    }

    @Test
    void aPlannedDeletionStartsNotBeforeItsDay() throws Exception {
        AccountCall browser = AccountCall.withAFreshLogin(user.sub);
        answerOf(202, browser.delete());
        account.letPass(ClosingAccount.WAIT - 5);
        round.run(user.sub);
        account.assertNothingHappened("NEW PLANNED");

        account.letPass(5);
        round.run(user.sub);

        account.assertKeysAreGone();
        assertEquals("CLOSING RUNNING", stateOf(browser.account()));
        assertRefused(409, "state_conflict", browser.cancel());
    }

    /** The round finds only due tasks, so no other test sees when the step forgets the day. */
    @Test
    void theFirstStepItselfRefusesATaskBeforeItsDay() throws Exception {
        answerOf(202, AccountCall.withAFreshLogin(user.sub).delete());
        account.letPass(ClosingAccount.WAIT - 5);

        assertFalse(lockOut());
        account.assertNothingHappened("NEW PLANNED");

        account.letPass(5);
        assertTrue(lockOut());
        account.assertNothingHappened("LOCKED_OUT RUNNING");
    }

    private boolean lockOut() {
        UUID task = UUID.fromString(user.texts(ClosingAccount.TASK_ID).getFirst());
        return users.connection.asUser(user.sub, tx -> new AccountStepDao().lockOut(tx, task));
    }

    /** Its entry would delete the account after a restore. */
    @Test
    void aCancelledDeletionKeepsTheKeysAndHasNoEntry() throws Exception {
        AccountCall browser = AccountCall.withAFreshLogin(user.sub);
        answerOf(202, browser.delete());
        answerOf(200, browser.cancel());
        account.letPass(ClosingAccount.WAIT);

        round.run(user.sub);

        account.assertNothingHappened("NEW CANCELLED");
        assertEquals(200, user.unlock().statusCode());
    }

    /** No way to such a session is known. The step ends it all the same. */
    @Test
    void aSessionAndACheckThatAreStillThereGo() throws Exception {
        AccountCall phone = AccountCall.withAFreshLogin(user.sub);
        answerOf(202, phone.delete());
        user.change("UPDATE vault.app_user SET state = 'ACTIVE'");
        AccountCall desktop = AccountCall.withAnOpenVault(user);
        desktop.passed(CheckPurpose.DELETE_ACCOUNT);
        user.change("UPDATE vault.app_user SET state = 'CLOSING'");
        assertEquals("1 true", user.sessions() + " " + isOpen());
        account.letPass(ClosingAccount.WAIT);

        round.run(user.sub);

        account.assertKeysAreGone();
        assertEquals("0 false", user.sessions() + " " + isOpen());
        assertEquals(List.of(), user.checks());
        assertRefused(409, "account_closing", desktop.browser().get("/api/vault"));
    }

    /** RestoredDeletionTest says why the other entries have the "sub" too. */
    @Test
    void theEntryOfAUserWithoutAVaultHasOnlyTheSub() throws Exception {
        String sub = users.users.add();
        answerOf(202, AccountCall.withAFreshLogin(sub).delete());
        users.connection.asUser(sub, tx -> DeletionRound.letPass(tx, ClosingAccount.WAIT));

        round.run(sub);

        assertEquals(List.of("ROWS RUNNING"), texts(sub, ClosingAccount.TASK));
        JsonObject entry = account.entryOf(texts(sub, ClosingAccount.TASK_ID).getFirst());
        assertEquals(Set.of("sub", "targetType", "at"), entry.fieldNames());
        assertEquals(sub, entry.getString("sub"));
    }

    private boolean isOpen() {
        return vaults.openNow().contains(user.vault().id());
    }

    private static List<String> texts(String sub, String sql) {
        return users.connection.asUser(
                sub, tx -> tx.list(sql, Binder.NONE, row -> row.getString(1)));
    }
}
