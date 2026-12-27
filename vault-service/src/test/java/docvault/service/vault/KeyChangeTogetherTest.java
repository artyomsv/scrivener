package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.db.Tx;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.BetweenCheckAndWrite.Change;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What others change while a key change runs (docs/spec/01, section 16.1). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "FR-17"})
class KeyChangeTogetherTest {

    private static final MethodKind CODE = MethodKind.VAULT_CODE;
    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;
    private static final long LONG_SECONDS = 30;
    private static final String SESSIONS = "SELECT id::text FROM session.vault_session";
    private static final String EPOCH = "SELECT epoch::text FROM vault.vault";

    private static KeyChangeUsers users;

    @Inject OpenVaults vaults;

    private User user;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new KeyChangeUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void openAVault() throws Exception {
        user = users.open();
    }

    @AfterEach
    void closeTheVaults() {
        KeyChangeUsers.switchOn();
        TestPlaces.free(vaults);
    }

    /** The person who changed the key has its other half. The new vault key must not go there. */
    @Test
    void aPublicKeyThatChangesNowStopsTheChange() throws Exception {
        String paper = KeyChangeUsers.method(user, PAPER).getString("id");
        byte[] foreign =
                TestKeys.publicKeyOf(user.vault(), new MethodId(UUID.fromString(paper)), CODE);

        assertRefused(
                500,
                "internal_error",
                replaceDuring(() -> BetweenCheckAndWrite.changeTheKeyOf(paper, foreign)));

        assertEquals(List.of("1"), user.texts(EPOCH));
    }

    @Test
    void aMethodThatGoesNowStopsTheChange() throws Exception {
        String paper = KeyChangeUsers.method(user, PAPER).getString("id");

        assertRefused(
                409,
                "method_list_damaged",
                replaceDuring(() -> BetweenCheckAndWrite.remove(paper)));

        assertEquals(List.of("1"), user.texts(EPOCH));
        assertEquals("SECURITY_ALARM", user.accessLog().getLast());
    }

    /** The lock does not wait. The change finds no session at its end and is rolled back. */
    @Test
    void aLockStopsTheChange() throws Exception {
        HttpResponse<String> answer =
                replaceDuring(() -> assertEquals(204, user.browser.lock().statusCode()));

        assertRefused(423, "vault_locked", answer);
        assertEquals(List.of("1"), user.texts(EPOCH));
        assertEquals(0, user.sessions());
        assertEquals(200, user.unlock().statusCode());
    }

    /**
     * The change holds its own session and waits for the other one. This transaction holds the
     * other one and then wants the first one. PostgreSQL stops one of the two, and it runs again.
     */
    @Test
    void aDeadlockWithTheSessionsEndsWithOneWholeState() throws Exception {
        String own = user.texts(SESSIONS).getFirst();
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());
        assertEquals(200, other.keepCookie(other.unlock(CODE, TestKeys.CODE_KEY)).statusCode());
        String second =
                user.texts(SESSIONS).stream()
                        .filter(id -> !id.equals(own))
                        .findFirst()
                        .orElseThrow();
        String method = users.enrolled(user, CODE);
        AtomicReference<Future<HttpResponse<String>>> change = new AtomicReference<>();

        int status;
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            users.users.connection.asUser(
                    user.sub,
                    tx -> {
                        end(tx, second);
                        if (change.get() == null) {
                            change.set(
                                    thread.submit(() ->
                                            user.browser.test(
                                                    CODE, method, KeyChangeUsers.NEW_KEY)));
                            UnlockUsers.done(() -> {
                                BetweenCheckAndWrite.waitUntilOneWaits();
                                return true;
                            });
                        }
                        return end(tx, own);
                    });
            status = change.get().get(LONG_SECONDS, TimeUnit.SECONDS).statusCode();
        }

        boolean isChanged = status == 200;
        assertEquals(isChanged ? 200 : 423, status);
        assertEquals(List.of(isChanged ? "2" : "1"), user.texts(EPOCH));
        assertEquals(0, user.sessions());
        assertUnlocks(isChanged ? KeyChangeUsers.NEW_KEY : TestKeys.CODE_KEY);
    }

    private void assertUnlocks(String key) throws Exception {
        TestPlaces.free(vaults);
        assertEquals(200, user.browser.unlock(CODE, key).statusCode());
    }

    private static int end(Tx tx, String session) {
        return tx.update(
                "DELETE FROM session.vault_session WHERE id = ?",
                statement -> statement.setObject(1, UUID.fromString(session)));
    }

    /** The change waits for the row of the old code, which it removes first. */
    private HttpResponse<String> replaceDuring(Change change) throws Exception {
        String old = KeyChangeUsers.method(user, CODE).getString("id");
        String method = users.enrolled(user, CODE);
        return new BetweenCheckAndWrite(users.users, user)
                .make(old, () -> user.browser.test(CODE, method, KeyChangeUsers.NEW_KEY), change);
    }
}
