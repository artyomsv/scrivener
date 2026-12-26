package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.logIn;
import static docvault.service.vault.VaultCall.made;
import static docvault.service.vault.VaultCall.postBy;
import static docvault.service.vault.VaultCall.postTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.PoolSettings;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** POST /api/vault/methods with a real login and the real database. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "FR-04", "FR-17", "NFR-10"})
class NewMethodCallTest {

    private static final String PATH = "/api/vault/methods";

    /** The number counts all that a method gets later: keys, epoch, label and times. */
    private static final String METHODS =
            """
            SELECT concat_ws(' ', id, kind, state,
                             num_nonnulls(public_key, sealed_vault_key, epoch, locked_content,
                                          tested_at, last_used_at))
              FROM vault.unlock_method ORDER BY kind DESC, state
            """;

    private static final String KEYS = "SELECT record_id::text FROM vault.idempotency_key";

    private static TestUsers users;
    private static OneConnection connection;

    private String sub;
    private TestBrowser browser;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new TestUsers();
        connection = new OneConnection();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
        connection.close();
    }

    @BeforeEach
    void openTheBrowser() throws Exception {
        sub = users.add();
        browser = logIn(sub);
        browser.me();
    }

    @Test
    void aNewMethodHasNoKey() throws Exception {
        made(postBy(browser, "{}"));

        JsonObject code = made(post(MethodKind.VAULT_CODE, null));
        JsonObject key = made(post(MethodKind.RECOVERY_KEY, null));

        assertEquals("VAULT_CODE", code.getString("kind"));
        assertEquals("UNTESTED", code.getString("state"));
        assertEquals(
                List.of(
                        code.getString("id") + " VAULT_CODE UNTESTED 0",
                        key.getString("id") + " RECOVERY_KEY UNTESTED 0"),
                rows(METHODS));
        assertEquals(
                new JsonArray().add(code).add(key),
                VaultCall.read(browser).getJsonArray("methods"));
    }

    @Test
    void anUnfinishedRecoveryKeyIsReplacedOnlyByItsName() throws Exception {
        users.addVault(sub, "SETUP");
        MethodId old = addMethod(MethodKind.RECOVERY_KEY, MethodState.UNTESTED);

        assertRefused(409, "state_conflict", post(MethodKind.RECOVERY_KEY, null));
        assertEquals(List.of(old.value() + " RECOVERY_KEY UNTESTED 0"), rows(METHODS));

        String id = made(post(MethodKind.RECOVERY_KEY, old)).getString("id");
        assertEquals(List.of(id + " RECOVERY_KEY UNTESTED 0"), rows(METHODS));
    }

    /** The code needs a new start. The enrolled paper can exist, so it needs a new vault key. */
    @ParameterizedTest
    @CsvSource({
        "VAULT_CODE, UNTESTED, 409, state_conflict",
        "VAULT_CODE, ENROLLED, 409, state_conflict",
        "RECOVERY_KEY, ENROLLED, 423, vault_locked"
    })
    void aRefusedCallChangesNothing(MethodKind kind, MethodState state, int status, String code)
            throws Exception {
        users.addVault(sub, "SETUP");
        MethodId old = addMethod(kind, state);
        List<String> before = rows(METHODS);

        assertRefused(status, code, post(kind, old));

        assertEquals(before, rows(METHODS));
        assertEquals(List.of(), rows(KEYS));
    }

    @Test
    void aKindNeverHasMoreThanTwoRows() throws Exception {
        users.addVault(sub, "SETUP");
        MethodId active = addMethod(MethodKind.VAULT_CODE, MethodState.ACTIVE);

        made(post(MethodKind.VAULT_CODE, active));
        String last = made(post(MethodKind.VAULT_CODE, active)).getString("id");

        List<String> rows = rows(METHODS);
        assertEquals(2, rows.size());
        assertTrue(rows.getFirst().startsWith(active.value() + " VAULT_CODE ACTIVE"));
        assertEquals(last + " VAULT_CODE UNTESTED 0", rows.getLast());
    }

    @ParameterizedTest
    @EnumSource
    void anActiveVaultNeedsAFreshCheck(MethodKind kind) throws Exception {
        users.addVault(sub, "ACTIVE");
        MethodId active = addMethod(kind, MethodState.ACTIVE);
        List<String> before = rows(METHODS);

        assertRefused(403, "fresh_check_required", post(kind, active));
        assertRefused(403, "fresh_check_required", post(kind, null));

        assertEquals(before, rows(METHODS));
        assertEquals(List.of(), rows(KEYS));
    }

    @Test
    void theMethodOfAnotherUserIsTheSameAsNone() throws Exception {
        users.addVault(sub, "SETUP");
        String b = users.add();
        users.addRow(b);
        users.addVault(b, "SETUP");
        MethodId foreign =
                connection.asUser(
                        b,
                        tx -> TestMethods.add(tx, MethodKind.RECOVERY_KEY, MethodState.UNTESTED));

        for (MethodId method : List.of(foreign, new MethodId(UUID.randomUUID()))) {
            assertRefused(404, "not_found", post(MethodKind.RECOVERY_KEY, method));
        }

        assertEquals(List.of(), rows(METHODS));
        assertEquals(List.of(foreign.value() + " RECOVERY_KEY UNTESTED 0"), rows(b, METHODS));
    }

    @Test
    void theSameRequestAgainGivesTheSameMethod() throws Exception {
        users.addVault(sub, "SETUP");
        String key = UUID.randomUUID().toString();
        String body = bodyOf(MethodKind.VAULT_CODE, null);

        JsonObject first = made(postTo(browser, PATH, body, key));

        assertEquals(first, made(postTo(browser, PATH, body, key)));
        assertEquals(1, rows(METHODS).size());
    }

    @Test
    void withoutAVaultAndWithoutALoginThereIsNoMethod() throws Exception {
        assertRefused(404, "not_found", post(MethodKind.VAULT_CODE, null));
        String body = bodyOf(MethodKind.VAULT_CODE, null);
        assertEquals(401, postTo(TestBrowser.open(), PATH, body, newKey()).statusCode());
    }

    /** Nothing can lock a label yet. A code or a key has no field at all. */
    @ParameterizedTest
    @CsvSource(
            delimiter = ';',
            value = {
                "{\"kind\": \"VAULT_CODE\", \"label\": \"CANARY-label\"}; 423; vault_locked",
                "{\"kind\": \"VAULT_CODE\", \"label\": \"CANARY-\\u0007\"}; 400; invalid_field",
                "{\"kind\": \"CANARY-kind\"}; 400; invalid_field",
                "{\"kind\": \"VAULT_CODE\", \"replaces\": \"CANARY-id\"}; 400; invalid_field",
                "{\"kind\": \"VAULT_CODE\", \"code\": \"CANARY-code\"}; 400; malformed_request",
                "{\"CANARY-field\": \"CANARY-code\"}; 400; malformed_request",
                "{}; 400; invalid_field"
            })
    void aWrongBodyIsInNoLogAndNoAnswer(String body, int status, String code) {
        users.addVault(sub, "SETUP");

        List<JsonObject> lines =
                LogLines.ofRequests(() ->
                        UnlockUsers.done(() -> {
                            assertRefused(status, code, postTo(browser, PATH, body, newKey()));
                            return true;
                        }));

        String log = lines.toString();
        assertTrue(log.contains(PATH), log);
        assertFalse(log.contains("CANARY-"), log);
        assertFalse(log.contains(sub), log);
        assertEquals(List.of(), rows(METHODS));
    }

    private MethodId addMethod(MethodKind kind, MethodState state) {
        return connection.asUser(sub, tx -> TestMethods.add(tx, kind, state));
    }

    private HttpResponse<String> post(MethodKind kind, MethodId replaces) throws Exception {
        return postTo(browser, PATH, bodyOf(kind, replaces), newKey());
    }

    private static String bodyOf(MethodKind kind, MethodId replaces) {
        JsonObject body = new JsonObject().put("kind", kind.name());
        return (replaces == null ? body : body.put("replaces", replaces.value().toString()))
                .encode();
    }

    private static String newKey() {
        return UUID.randomUUID().toString();
    }

    private List<String> rows(String sql) {
        return rows(sub, sql);
    }

    private static List<String> rows(String user, String sql) {
        return connection.asUser(user, tx -> tx.list(sql, Binder.NONE, row -> row.getString(1)));
    }
}
