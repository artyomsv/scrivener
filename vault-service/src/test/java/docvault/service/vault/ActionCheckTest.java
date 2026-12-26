package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.made;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The check for an action passes only with a right unlock key (docs/spec/01, section 14). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-18", "NFR-10"})
class ActionCheckTest {

    private static final List<CheckPurpose> ACTIONS =
            List.of(
                    CheckPurpose.REPLACE_VAULT_CODE,
                    CheckPurpose.REPLACE_RECOVERY_KEY,
                    CheckPurpose.LOST_METHOD,
                    CheckPurpose.EXPORT,
                    CheckPurpose.GIVE_CONSENT,
                    CheckPurpose.DELETE_ACCOUNT);

    private static UnlockUsers users;

    @Inject OpenVaults vaults;

    private User user;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void openAVault() throws Exception {
        user = users.add();
        assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    static Stream<Arguments> eachActionWithEachKind() {
        return ACTIONS.stream()
                .flatMap(purpose ->
                        Stream.of(MethodKind.values()).map(kind -> Arguments.of(purpose, kind)));
    }

    @ParameterizedTest
    @MethodSource("eachActionWithEachKind")
    void onlyTheKeyOfTheMethodPassesIt(CheckPurpose purpose, MethodKind kind) throws Exception {
        boolean isCode = kind == MethodKind.VAULT_CODE;
        String right = isCode ? TestKeys.CODE_KEY : TestKeys.RECOVERY_KEY;
        String wrong = isCode ? TestKeys.RECOVERY_KEY : TestKeys.CODE_KEY;

        assertRefused(422, "unlock_failed", user.browser.send(start(user, purpose, kind), wrong));
        assertEquals(List.of("FAILED", "USED"), user.checks());

        String check = start(user, purpose, kind);
        assertEquals(List.of("FAILED", "STARTED", "USED"), user.checks());
        HttpResponse<String> answer = user.browser.send(check, right);
        assertEquals(200, answer.statusCode(), answer::body);
        JsonObject passed = new JsonObject(answer.body());
        assertEquals("PASSED", passed.getString("state"));
        assertEquals(purpose.name(), passed.getString("purpose"));
        assertEquals(List.of(), UnlockCall.vaultCookies(answer));
        assertRefused(409, "state_conflict", user.browser.send(check, right));
    }

    @Test
    void aPassedCheckGetsTwoNewMinutes() throws Exception {
        String check = start(user, CheckPurpose.EXPORT, MethodKind.VAULT_CODE);
        user.change(
                """
                UPDATE session.unlock_check SET expires_at = now() + interval '30 seconds'
                 WHERE state = 'STARTED'
                """);

        JsonObject passed = new JsonObject(user.browser.send(check, TestKeys.CODE_KEY).body());

        Duration left =
                Duration.between(Instant.now(), Instant.parse(passed.getString("expiresAt")));
        assertTrue(left.compareTo(Duration.ofSeconds(60)) > 0, left::toString);
        assertTrue(left.compareTo(Duration.ofSeconds(150)) < 0, left::toString);
    }

    /** An older check of another purpose goes on. */
    @Test
    void aNewCheckEndsTheOlderOneOfTheSamePurpose() throws Exception {
        String old = start(user, CheckPurpose.EXPORT, MethodKind.VAULT_CODE);
        String other = start(user, CheckPurpose.GIVE_CONSENT, MethodKind.VAULT_CODE);
        start(user, CheckPurpose.EXPORT, MethodKind.RECOVERY_KEY);

        assertRefused(409, "state_conflict", user.browser.send(old, TestKeys.CODE_KEY));
        assertEquals(200, user.browser.send(other, TestKeys.CODE_KEY).statusCode());
    }

    @Test
    void aVaultThatIsLockedNowPassesNothing() throws Exception {
        String check = start(user, CheckPurpose.DELETE_ACCOUNT, MethodKind.VAULT_CODE);
        assertEquals(204, user.browser.lock().statusCode());

        assertRefused(423, "vault_locked", user.browser.send(check, TestKeys.CODE_KEY));

        assertEquals(List.of("STARTED", "USED"), user.checks());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "UPDATE vault.vault SET method_list_check = sha256('TEST')",
                "UPDATE vault.unlock_method SET public_key = sha256('TEST')"
                        + " WHERE kind = 'VAULT_CODE'",
                "UPDATE vault.unlock_method SET public_key = sha256('TEST')"
                        + " WHERE kind = 'RECOVERY_KEY'"
            })
    void aChangedListIsAnAlarm(String change) throws Exception {
        String check = start(user, CheckPurpose.LOST_METHOD, MethodKind.VAULT_CODE);
        user.change(change);

        String log =
                LogLines.ofRequests(() ->
                                UnlockUsers.done(() -> {
                                    assertRefused(
                                            409,
                                            "method_list_damaged",
                                            user.browser.send(check, TestKeys.CODE_KEY));
                                    return null;
                                }))
                        .toString();

        assertTrue(log.contains("security_alarm"), log);
        assertEquals(List.of("FAILED", "USED"), user.checks());
        assertEquals("SECURITY_ALARM", user.accessLog().getLast());
    }

    @Test
    void theUnlockKeyIsInNoLogAndNoRow() throws Exception {
        String check = start(user, CheckPurpose.EXPORT, MethodKind.RECOVERY_KEY);
        String key = TestKeys.RECOVERY_KEY;

        String log =
                LogLines.ofRequests(() ->
                                UnlockUsers.done(() -> {
                                    assertEquals(200, user.browser.send(check, key).statusCode());
                                    return null;
                                }))
                        .toString();

        assertTrue(log.contains("/api/vault/checks/{checkId}/unlock-key"), log);
        String rows = AllRows.text().replace("\n", "").replace("\r", "");
        assertTrue(rows.contains(check), "the search finds the row of the check");
        List<String> forbidden =
                new ArrayList<>(UnlockCallTest.formsOf(key.getBytes(StandardCharsets.US_ASCII)));
        forbidden.add(key);
        for (String text : forbidden) {
            assertFalse(rows.contains(text), "the database");
            assertFalse(log.contains(text), "the log");
        }
    }

    @Test
    void theCheckOfAnotherUserIsTheSameAsNone() throws Exception {
        String foreign = start(user, CheckPurpose.EXPORT, MethodKind.VAULT_CODE);
        User other = users.add();
        assertEquals(200, other.browser.keepCookie(other.unlock()).statusCode());

        assertRefused(404, "not_found", other.browser.send(foreign, TestKeys.CODE_KEY));

        assertEquals(List.of("STARTED", "USED"), user.checks());
    }

    private static String start(User user, CheckPurpose purpose, MethodKind kind) throws Exception {
        return made(user.browser.start(purpose, kind, null)).getString("id");
    }
}
