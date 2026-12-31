package docvault.service.vault;

import static docvault.service.vault.AccountCall.answerOf;
import static docvault.service.vault.AccountCall.stateOf;
import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.RowLocks;
import docvault.service.db.Tx;
import docvault.service.document.UploadRows;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The deletion of the account next to other work, and which rows it locks for that. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("FR-16")
class DeleteAccountDuringWorkTest {

    /** The service cannot change the time of a task, so the test makes the task again. */
    private static final String DUE_YESTERDAY =
            """
            INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, due_at)
            SELECT gen_random_uuid(), owner_sub, id, 'ACCOUNT', now() - interval '1 day'
              FROM vault.vault RETURNING id::text
            """;

    private static UnlockUsers users;

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;

    private final TestFlag flag = TestFlag.on(Features.ACCOUNT_DELETION);

    @BeforeAll
    static void connect() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @AfterEach
    void closeTheVaults() {
        storage.memory.afterPut = name -> {};
        flag.close();
        TestPlaces.free(vaults);
    }

    /** All bytes are in S3, and only the last transaction of the upload is missing. */
    @Test
    void anUploadThatRunsStoresNothing() throws Exception {
        User user = users.add();
        AccountCall desktop = AccountCall.withAnOpenVault(user);
        AccountCall phone = AccountCall.withAFreshLogin(user.sub);
        UUID upload = users.connection.asUser(user.sub, UploadRows::announce);
        AtomicReference<HttpResponse<String>> deletion = new AtomicReference<>();
        storage.memory.afterPut = name -> deletion.set(UnlockUsers.done(phone::delete));

        HttpResponse<String> answer = put(desktop, upload);

        answerOf(202, deletion.get());
        assertRefused(423, "vault_locked", answer);
        assertEquals(List.of("1"), user.texts("SELECT version::text FROM vault.upload"));
        assertEquals(List.of(), user.texts("SELECT id::text FROM vault.document"));
        assertEquals(
                List.of("DELETE_PENDING"), user.texts("SELECT state FROM vault.stored_object"));
        assertEquals("CLOSING PLANNED", stateOf(phone.account()));
    }

    /** The service was away on the last day. Until something starts the task, nothing is lost. */
    @Test
    void aCancelAfterTheLastDayStillWorks() throws Exception {
        User user = users.add();
        AccountCall browser = AccountCall.withAFreshLogin(user.sub);
        answerOf(202, browser.delete());
        users.connection.asUser(
                user.sub,
                tx -> {
                    run(tx, "DELETE FROM vault.deletion_task RETURNING id::text");
                    run(tx, DUE_YESTERDAY);
                    return true;
                });

        assertEquals("ACTIVE", stateOf(answerOf(200, browser.cancel())));

        assertEquals(
                List.of("CANCELLED true"),
                user.texts(
                        "SELECT concat_ws(' ', state, (due_at < now())::text)"
                                + " FROM vault.deletion_task"));
    }

    /**
     * Each transaction locks the vault before the user (docs/spec/02, rule R4). In the other order,
     * two of them could wait for each other.
     */
    @Test
    void theVaultIsLockedBeforeTheUser() throws Exception {
        User user = users.add();
        AccountCall phone = AccountCall.withAFreshLogin(user.sub);

        HttpResponse<String> answer =
                whileItWaits(
                        user.sub,
                        phone,
                        tx -> run(tx, "SELECT id::text FROM vault.vault FOR NO KEY UPDATE"),
                        // With NOWAIT this fails when the request already holds the row.
                        tx -> run(tx, "SELECT sub FROM vault.app_user FOR NO KEY UPDATE NOWAIT"));

        answerOf(202, answer);
    }

    /** Else the deletion would never find this vault: the task has its ID. */
    @Test
    void aVaultThatIsMadeAtTheSameTimeIsInTheTask() throws Exception {
        String sub = users.users.add();
        AccountCall phone = AccountCall.withAFreshLogin(sub);

        HttpResponse<String> answer =
                whileItWaits(
                        sub,
                        phone,
                        tx ->
                                run(
                                        tx,
                                        "INSERT INTO vault.vault (id, owner_sub)"
                                                + " SELECT gen_random_uuid(), sub"
                                                + " FROM vault.app_user RETURNING id::text"),
                        tx -> {});

        answerOf(202, answer);
        assertEquals(
                List.of("true"),
                users.connection.asUser(
                        sub,
                        tx ->
                                tx.list(
                                        "SELECT (t.vault_id = v.id)::text"
                                                + " FROM vault.deletion_task t, vault.vault v",
                                        Binder.NONE,
                                        row -> row.getString(1))));
    }

    /** The deletion waits for what "before" locks. Then "then" runs, and the transaction ends. */
    private static HttpResponse<String> whileItWaits(
            String sub, AccountCall browser, Consumer<Tx> before, Consumer<Tx> then)
            throws Exception {
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<HttpResponse<String>> answer =
                    users.connection.asUser(
                            sub,
                            tx -> {
                                before.accept(tx);
                                Future<HttpResponse<String>> sent =
                                        thread.submit(() -> browser.delete());
                                RowLocks.untilOneWaits();
                                then.accept(tx);
                                return sent;
                            });
            return answer.get();
        }
    }

    private static void run(Tx tx, String sql) {
        assertEquals(1, tx.list(sql, Binder.NONE, row -> row.getString(1)).size(), sql);
    }

    private static HttpResponse<String> put(AccountCall desktop, UUID upload) throws Exception {
        return desktop.browser()
                .send(
                        "PUT",
                        "/api/uploads/" + upload + "/content",
                        BodyPublishers.ofString(UploadRows.CONTENT),
                        "X-Docvault-Request",
                        "1",
                        "Origin",
                        "https://localhost:8443",
                        "Content-Type",
                        "application/octet-stream");
    }
}
