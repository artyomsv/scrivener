package docvault.service.vault;

import static docvault.service.vault.AccountCall.answerOf;
import static docvault.service.vault.AccountCall.stateOf;
import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.postBy;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.db.StoredRow;
import docvault.service.deletion.AccountRound;
import docvault.service.document.DocumentRows;
import docvault.service.log.LogLines;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.period.TestPeriods;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.ObjectName;
import docvault.service.storage.TestStorage;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.web.ChangesCall;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The whole way from the request of the person to the step ROWS, with the beans of the service. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-16", "NFR-55"})
class DeletedAccountDataTest {

    private static final String FILES = "SELECT object_name::text FROM vault.stored_object";

    private static UnlockUsers users;

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;
    @Inject AccountRound round;

    private TestFlag flag;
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
        user = addUser();
    }

    @AfterEach
    void closeTheVaults() {
        flag.close();
        TestPlaces.free(vaults);
    }

    /** With a document, its file and a year. */
    private User addUser() throws Exception {
        User made = users.add();
        users.connection.asUser(made.sub, tx -> DocumentRows.addWithFile(tx, storage.memory));
        users.connection.asUser(made.sub, TestPeriods::add);
        return made;
    }

    @Test
    void oneRoundDeletesAllButTheLogin() throws Exception {
        AccountCall browser = AccountCall.withAnOpenVault(user);
        ObjectName file = fileOf(user);
        ClosingAccount account = new ClosingAccount(users, user, storage.deleted);
        ChangesCall changes = ChangesCall.startedBy(browser.browser());
        answerOf(202, browser.delete(browser.passed(CheckPurpose.DELETE_ACCOUNT)));
        List<String> log = user.accessLog();
        assertTrue(storage.memory.files.containsKey(file));

        List<JsonObject> lines = LogLines.of(() -> round.run(user.sub));

        assertFalse(lines.toString().contains("deletion_run_failed"), lines::toString);
        assertEquals(
                Map.of(
                        "audit.access_log",
                        (long) log.size(),
                        "vault.app_user",
                        1L,
                        "vault.deletion_task",
                        1L),
                AllRows.of(users.connection, user.sub).stream()
                        .collect(Collectors.groupingBy(StoredRow::table, Collectors.counting())));
        assertEquals(List.of("ROWS RUNNING"), user.texts(ClosingAccount.TASK));
        assertFalse(storage.memory.files.containsKey(file));
        assertTrue(account.hasEntry());
        assertEquals(log, user.accessLog());
        JsonObject next = changes.next();
        assertEquals(true, next.getBoolean("reset"), "the feed is gone");
        assertEquals(List.of(), ChangesCall.itemsOf(next));
    }

    /** The login still works, and it must not make a new vault beside the task. */
    @Test
    void withoutTheVaultTheAccountStaysClosed() throws Exception {
        AccountCall browser = AccountCall.withAnOpenVault(user);
        answerOf(202, browser.delete(browser.passed(CheckPurpose.DELETE_ACCOUNT)));
        round.run(user.sub);
        List<StoredRow> before = AllRows.of(users.connection, user.sub);

        assertEquals("CLOSING RUNNING", stateOf(browser.account()));
        assertEquals("CLOSING", browser.browser().me().getString("appState"));
        assertRefused(409, "account_closing", postBy(browser.browser(), "{}"));
        assertRefused(409, "account_closing", browser.browser().get("/api/vault"));
        assertRefused(409, "state_conflict", browser.cancel());
        assertRefused(409, "state_conflict", AccountCall.withAFreshLogin(user.sub).delete());
        round.run(user.sub);

        assertEquals(
                "",
                StoredRow.changes(
                        withoutTheLog(before),
                        withoutTheLog(AllRows.of(users.connection, user.sub))));
    }

    /** A login adds a line. */
    private static List<StoredRow> withoutTheLog(List<StoredRow> rows) {
        return rows.stream().filter(row -> !row.table().equals("audit.access_log")).toList();
    }

    @Test
    void anotherUserKeepsTheRowsTheFileAndTheOpenVault() throws Exception {
        User other = addUser();
        AccountCall desktop = AccountCall.withAnOpenVault(other);
        ObjectName file = fileOf(other);
        byte[] bytes = storage.memory.files.get(file).clone();
        List<StoredRow> before = AllRows.of(users.connection, other.sub);
        AccountCall browser = AccountCall.withAnOpenVault(user);
        answerOf(202, browser.delete(browser.passed(CheckPurpose.DELETE_ACCOUNT)));

        round.run(user.sub);

        assertEquals(List.of("ROWS RUNNING"), user.texts(ClosingAccount.TASK));
        assertEquals("", StoredRow.changes(before, AllRows.of(users.connection, other.sub)));
        assertArrayEquals(bytes, storage.memory.files.get(file));
        assertEquals(200, desktop.browser().get("/api/vault").statusCode());
    }

    private static ObjectName fileOf(User user) {
        return new ObjectName(UUID.fromString(user.texts(FILES).getFirst()));
    }
}
