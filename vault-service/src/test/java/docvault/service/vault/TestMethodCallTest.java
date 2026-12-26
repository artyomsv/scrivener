package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.made;
import static docvault.service.vault.VaultCall.postTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.service.db.PoolSettings;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** TEST_METHOD and the end of the set-up, with a real login, real keys and the real database. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "FR-17"})
class TestMethodCallTest {

    private static final MethodKind CODE = MethodKind.VAULT_CODE;
    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;

    private static final String METHODS =
            "SELECT kind || ' ' || state FROM vault.unlock_method ORDER BY kind DESC, state";

    private static final String VAULT =
            "SELECT state || ' ' || (locked_content IS NOT NULL) FROM vault.vault";

    private static UnlockUsers users;

    @Inject OpenVaults vaults;

    private User user;
    private UnlockCall browser;

    /** The vault code. It is ENROLLED, and the vault is open in this browser. */
    private String code;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void enrolTheCode() throws Exception {
        user = users.addWithNewVault();
        browser = user.browser;
        code = browser.addMethod(CODE);
        assertEquals(200, browser.enrol(CODE, code, TestKeys.CODE_KEY).statusCode());
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @Test
    void theTestedCodeOpensTheVaultDuringTheSetUp() throws Exception {
        HttpResponse<String> answer = browser.test(CODE, code, TestKeys.CODE_KEY);

        assertEquals(200, answer.statusCode(), answer::body);
        assertEquals("USED", new JsonObject(answer.body()).getString("state"));
        assertEquals(List.of(), UnlockCall.vaultCookies(answer));
        assertEquals(List.of("VAULT_CODE ACTIVE"), user.texts(METHODS));
        assertEquals(List.of("SETUP false"), user.texts(VAULT));
        assertEquals("METHOD_ADDED", user.accessLog().getLast());
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());
        assertEquals(200, other.unlock(CODE, TestKeys.CODE_KEY).statusCode());
    }

    @Test
    void bothTestedMethodsEndTheSetUp() throws Exception {
        String record = "/api/test-needs/session/" + user.vault().id().value();
        browser.test(CODE, code, TestKeys.CODE_KEY);
        assertRefused(409, "vault_setup_incomplete", browser.browser().get(record));

        testThePaper();

        assertEquals(List.of("VAULT_CODE ACTIVE", "RECOVERY_KEY ACTIVE"), user.texts(METHODS));
        assertEquals(List.of("ACTIVE true"), user.texts(VAULT));
        assertEquals("OPEN", browser.browser().me().getString("appState"));
        assertEquals(200, browser.browser().get(record).statusCode());
        assertEquals(
                List.of("VAULT_CREATED", "VAULT_UNLOCKED", "METHOD_ADDED", "METHOD_ADDED"),
                user.accessLog());
    }

    /** The unlock tests that the content of the vault opens. */
    @Test
    void afterTheSetUpEachMethodOpensTheVault() throws Exception {
        browser.test(CODE, code, TestKeys.CODE_KEY);
        testThePaper();
        TestPlaces.free(vaults);

        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());
        assertEquals(200, other.unlock(CODE, TestKeys.CODE_KEY).statusCode());
        assertEquals(200, other.unlock(PAPER, TestKeys.RECOVERY_KEY).statusCode());
        assertRefused(422, "unlock_failed", other.unlock(CODE, TestKeys.RECOVERY_KEY));
    }

    @Test
    void aWrongKeyLeavesTheMethodEnrolled() throws Exception {
        List<String> before = user.accessLog();

        assertRefused(422, "method_test_failed", browser.test(CODE, code, TestKeys.RECOVERY_KEY));

        assertEquals(List.of("VAULT_CODE ENROLLED"), user.texts(METHODS));
        assertEquals(List.of("FAILED", "USED"), user.checks());
        assertEquals(before, user.accessLog());
        assertEquals(200, browser.test(CODE, code, TestKeys.CODE_KEY).statusCode());
    }

    @Test
    void withoutTheOpenVaultThereIsNoTest() throws Exception {
        String waiting = made(browser.start(CheckPurpose.TEST_METHOD, CODE, code)).getString("id");
        UnlockCall other = UnlockCall.logIn(user.sub, Instant.now());
        assertRefused(423, "vault_locked", other.start(CheckPurpose.TEST_METHOD, CODE, code));
        assertRefused(404, "not_found", other.send(waiting, TestKeys.CODE_KEY));

        user.change("DELETE FROM session.vault_session");

        assertRefused(423, "vault_locked", browser.send(waiting, TestKeys.CODE_KEY));
        assertEquals(List.of("STARTED", "USED"), user.checks());
        assertEquals(List.of("VAULT_CODE ENROLLED"), user.texts(METHODS));
    }

    /** Everybody can seal something to a public key, and the check value does not hold it. */
    @Test
    void anotherSealedVaultKeyIsSeen() throws Exception {
        users.connection.asUser(
                user.sub,
                tx -> {
                    VaultRef vault = new VaultDao().mine(tx).orElseThrow();
                    MethodId id = new MethodId(UUID.fromString(code));
                    byte[] publicKey = TestKeys.publicKeyOf(vault, id, CODE);
                    byte[] sealed = TestKeys.seal(vault, id, publicKey, KeyBytes.random().copy());
                    return tx.update(
                            "UPDATE vault.unlock_method SET sealed_vault_key = ?",
                            statement -> statement.setBytes(1, sealed));
                });

        assertDamaged();
    }

    @Test
    void aChangedListActivatesNothing() throws Exception {
        user.change("UPDATE vault.vault SET method_list_check = decode(repeat('00', 32), 'hex')");

        assertDamaged();
    }

    /** The planted method must not hide behind the answer for a replacement. */
    @Test
    void aPlantedActiveMethodIsSeen() throws Exception {
        user.change(
                """
                INSERT INTO vault.unlock_method
                       (id, vault_id, kind, state, public_key, sealed_vault_key, epoch, tested_at)
                SELECT gen_random_uuid(), vault_id, kind, 'ACTIVE',
                       public_key, sealed_vault_key, epoch, now()
                  FROM vault.unlock_method
                """);

        assertRefused(409, "method_list_damaged", browser.test(CODE, code, TestKeys.CODE_KEY));

        assertEquals(List.of("VAULT_CODE ACTIVE", "VAULT_CODE ENROLLED"), user.texts(METHODS));
        assertEquals(List.of("FAILED", "USED"), user.checks());
        assertEquals("SECURITY_ALARM", user.accessLog().getLast());
    }

    /** The end of a replacement needs a key change, which does not exist yet. */
    @Test
    void aReplacementCannotEndYet() throws Exception {
        browser.test(CODE, code, TestKeys.CODE_KEY);
        String body = new JsonObject().put("kind", CODE.name()).put("replaces", code).encode();
        String next =
                made(postTo(
                                browser.browser(),
                                "/api/vault/methods",
                                body,
                                UUID.randomUUID().toString()))
                        .getString("id");
        assertEquals(200, browser.enrol(CODE, next, TestKeys.RECOVERY_KEY).statusCode());

        assertRefused(409, "state_conflict", browser.test(CODE, next, TestKeys.RECOVERY_KEY));

        assertEquals(List.of("VAULT_CODE ACTIVE", "VAULT_CODE ENROLLED"), user.texts(METHODS));
        assertEquals(List.of("STARTED", "USED", "USED", "USED"), user.checks());
    }

    @Test
    void noKeyIsInTheLogOrInAnAnswer() {
        List<HttpResponse<String>> answers = new ArrayList<>();
        String log =
                LogLines.ofRequests(
                                () -> {
                                    answers.add(
                                            UnlockUsers.done(() ->
                                                    browser.test(
                                                            CODE, code, TestKeys.RECOVERY_KEY)));
                                    answers.add(
                                            UnlockUsers.done(() ->
                                                    browser.test(CODE, code, TestKeys.CODE_KEY)));
                                })
                        .toString();

        assertEquals(List.of(422, 200), answers.stream().map(HttpResponse::statusCode).toList());
        assertTrue(log.contains("/api/vault/checks/{checkId}/unlock-key"), log);
        assertFalse(log.contains("TEST-unlock-key"), log);
        assertFalse(answers.stream().anyMatch(one -> one.body().contains("TEST-unlock-key")));
    }

    private void testThePaper() throws Exception {
        String paper = browser.addMethod(PAPER);
        assertEquals(200, browser.enrol(PAPER, paper, TestKeys.RECOVERY_KEY).statusCode());
        assertEquals(200, browser.test(PAPER, paper, TestKeys.RECOVERY_KEY).statusCode());
    }

    private void assertDamaged() throws Exception {
        assertRefused(409, "method_list_damaged", browser.test(CODE, code, TestKeys.CODE_KEY));
        assertEquals(List.of("VAULT_CODE ENROLLED"), user.texts(METHODS));
        assertEquals(List.of("FAILED", "USED"), user.checks());
        assertEquals("SECURITY_ALARM", user.accessLog().getLast());
    }
}
