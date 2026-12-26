package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.fromOurPage;
import static docvault.service.vault.VaultCall.logIn;
import static docvault.service.vault.VaultCall.made;
import static docvault.service.vault.VaultCall.postBy;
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
import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.EnumSource.Mode;

/** POST /api/vault/checks with a real login and the real database. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-02", "NFR-10", "NFR-12"})
class CheckStartCallTest {

    private static final String PATH = "/api/vault/checks";
    private static final String UNLOCK =
            "{\"purpose\": \"UNLOCK\", \"methodKind\": \"VAULT_CODE\"}";

    private static final String CHECKS =
            """
            SELECT concat_ws(' ', id, vault_id, method_id, purpose, state)
              FROM session.unlock_check
            """;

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
    void anUnlockStartsWithTheActiveMethod() throws Exception {
        users.addVault(sub, "ACTIVE");
        MethodId code = addMethod(sub, MethodKind.VAULT_CODE, MethodState.ACTIVE);
        addMethod(sub, MethodKind.VAULT_CODE, MethodState.UNTESTED);
        Instant before = Instant.now();

        JsonObject check = made(post(browser, UNLOCK));

        Duration life = Duration.between(before, Instant.parse((String) check.remove("expiresAt")));
        assertTrue(life.compareTo(Duration.ofSeconds(110)) > 0, life::toString);
        assertTrue(life.compareTo(Duration.ofSeconds(150)) < 0, life::toString);
        String vault = VaultCall.read(browser).getString("id");
        String id = UUID.fromString(check.getString("id")).toString();
        assertEquals(
                new JsonObject()
                        .put("id", id)
                        .put("vaultId", vault)
                        .put("purpose", "UNLOCK")
                        .put("state", "STARTED")
                        .put("methodId", code.value().toString()),
                check);
        assertEquals(
                List.of(String.join(" ", id, vault, code.value().toString(), "UNLOCK STARTED")),
                checksOf(sub));
    }

    /** The first run: there is no key yet, so the enrolment needs no open vault. */
    @Test
    void inTheSetUpOnlyTheNamedMethodIsEnrolled() throws Exception {
        made(postBy(browser, "{}"));
        MethodId code = addMethod(sub, MethodKind.VAULT_CODE, MethodState.UNTESTED);

        JsonObject check = made(post(browser, named(CheckPurpose.ENROL_METHOD, code)));

        assertEquals(code.value().toString(), check.getString("methodId"));
        assertRefused(409, "state_conflict", post(browser, UNLOCK));
        assertRefused(423, "vault_locked", post(browser, named(CheckPurpose.TEST_METHOD, code)));
        addMethod(sub, MethodKind.RECOVERY_KEY, MethodState.ENROLLED);
        assertRefused(423, "vault_locked", post(browser, named(CheckPurpose.ENROL_METHOD, code)));
    }

    @ParameterizedTest
    @EnumSource(mode = Mode.EXCLUDE, names = "UNLOCK")
    void aClosedVaultStartsNothingElse(CheckPurpose purpose) throws Exception {
        users.addVault(sub, "ACTIVE");
        MethodId code = addMethod(sub, MethodKind.VAULT_CODE, MethodState.ACTIVE);

        assertRefused(423, "vault_locked", post(browser, named(purpose, code)));

        assertEquals(List.of(), checksOf(sub));
    }

    @Test
    void theMethodOfAnotherUserIsTheSameAsNone() throws Exception {
        users.addVault(sub, "ACTIVE");
        addMethod(sub, MethodKind.VAULT_CODE, MethodState.ACTIVE);
        String b = users.add();
        users.addRow(b);
        users.addVault(b, "ACTIVE");
        MethodId foreign = addMethod(b, MethodKind.VAULT_CODE, MethodState.ACTIVE);
        MethodId nobodys = new MethodId(UUID.randomUUID());

        for (MethodId method : List.of(foreign, nobodys)) {
            assertRefused(404, "not_found", post(browser, named(CheckPurpose.UNLOCK, method)));
            assertRefused(404, "not_found", post(browser, named(CheckPurpose.TEST_METHOD, method)));
        }
        assertEquals(List.of(), checksOf(sub));
    }

    @Test
    void withoutAVaultAndWithoutALoginThereIsNoCheck() throws Exception {
        assertRefused(404, "not_found", post(browser, UNLOCK));
        assertEquals(401, post(TestBrowser.open(), UNLOCK).statusCode());
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = ';',
            value = {
                "{\"purpose\": \"UNLOCK\"}; methodKind required",
                "{\"methodKind\": \"VAULT_CODE\"}; purpose required",
                "{\"purpose\": \"TEST_METHOD\", \"methodKind\": \"VAULT_CODE\"}; methodId required",
                "{\"purpose\": \"CANARY-p\", \"methodKind\": \"VAULT_CODE\"}; purpose not_allowed"
            })
    void aWrongFieldIsNamed(String body, String fault) throws Exception {
        users.addVault(sub, "ACTIVE");

        HttpResponse<String> answer = post(browser, body);

        assertRefused(400, "invalid_field", answer);
        JsonArray fields = new JsonObject(answer.body()).getJsonArray("fields");
        assertEquals(1, fields.size());
        JsonObject field = fields.getJsonObject(0);
        assertEquals(fault, field.getString("name") + " " + field.getString("code"));
    }

    /** No body of this path can carry a code or a key. */
    @Test
    void aFieldForACodeIsRefused() throws Exception {
        users.addVault(sub, "ACTIVE");
        addMethod(sub, MethodKind.VAULT_CODE, MethodState.ACTIVE);
        String body = UNLOCK.replace("}", ", \"vaultCode\": \"CANARY-code\"}");

        assertRefused(400, "malformed_request", post(browser, body));

        assertEquals(List.of(), checksOf(sub));
    }

    /** L08: ten checks have failed. UnlockChecksTest shows how a check fails. */
    @Test
    void afterTenFailuresOnlyThisUserMustWait() throws Exception {
        String b = users.add();
        TestBrowser browserOfB = logIn(b);
        browserOfB.me();
        for (String user : List.of(sub, b)) {
            users.addVault(user, "ACTIVE");
            addMethod(user, MethodKind.VAULT_CODE, MethodState.ACTIVE);
        }
        for (int number = 0; number < FailureLimit.MAX_FAILED; number++) {
            made(post(browser, UNLOCK));
            failTheStartedOne();
        }

        for (TestBrowser device : List.of(browser, logIn(sub))) {
            HttpResponse<String> answer = post(device, UNLOCK);
            assertRefused(429, "too_many_requests", answer);
            assertEquals("600", answer.headers().firstValue("Retry-After").orElseThrow());
        }
        made(post(browserOfB, UNLOCK));
    }

    @Test
    void theLogNamesNoPersonAndNoMethod() {
        users.addVault(sub, "ACTIVE");
        MethodId code = addMethod(sub, MethodKind.VAULT_CODE, MethodState.ACTIVE);

        List<JsonObject> lines =
                LogLines.ofRequests(() -> {
                    try {
                        made(post(browser, UNLOCK));
                        post(browser, named(CheckPurpose.EXPORT, code));
                        post(browser, "{\"purpose\": \"CANARY-p\"}");
                    } catch (IOException e) {
                        throw new IllegalStateException(e);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                });

        String log = lines.toString();
        assertTrue(log.contains(PATH), log);
        for (String text : List.of(sub, code.value().toString(), "CANARY-", "VAULT_CODE")) {
            assertFalse(log.contains(text), log);
        }
    }

    private void failTheStartedOne() {
        connection.asUser(
                sub,
                tx ->
                        tx.update(
                                "UPDATE session.unlock_check SET state = 'FAILED', ended_at = now()"
                                        + " WHERE state = 'STARTED'",
                                Binder.NONE));
    }

    private static MethodId addMethod(String user, MethodKind kind, MethodState state) {
        return connection.asUser(user, tx -> TestMethods.add(tx, kind, state));
    }

    private static List<String> checksOf(String user) {
        return connection.asUser(user, tx -> tx.list(CHECKS, Binder.NONE, row -> row.getString(1)));
    }

    private static String named(CheckPurpose purpose, MethodId method) {
        return new JsonObject()
                .put("purpose", purpose.name())
                .put("methodKind", "VAULT_CODE")
                .put("methodId", method.value().toString())
                .encode();
    }

    private static HttpResponse<String> post(TestBrowser from, String body)
            throws IOException, InterruptedException {
        return from.send("POST", PATH, body, fromOurPage().toArray(String[]::new));
    }
}
