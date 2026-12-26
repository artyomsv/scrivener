package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.made;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** The check for a replacement passes only with a right unlock key. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-18", "NFR-10"})
class ActionCheckTest {

    private static final CheckPurpose PURPOSE = CheckPurpose.REPLACE_RECOVERY_KEY;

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

    @ParameterizedTest
    @EnumSource
    void eachOfTheTwoKeysPassesItAndAnotherOneDoesNot(MethodKind kind) throws Exception {
        boolean isCode = kind == MethodKind.VAULT_CODE;
        String right = isCode ? TestKeys.CODE_KEY : TestKeys.RECOVERY_KEY;
        String wrong = isCode ? TestKeys.RECOVERY_KEY : TestKeys.CODE_KEY;

        assertRefused(422, "unlock_failed", user.browser.send(start(user, kind), wrong));
        assertEquals(List.of("FAILED", "USED"), user.checks());

        HttpResponse<String> answer = user.browser.send(start(user, kind), right);
        assertEquals(200, answer.statusCode(), answer::body);
        assertEquals("PASSED", new JsonObject(answer.body()).getString("state"));
        assertEquals(List.of(), UnlockCall.vaultCookies(answer));
    }

    @Test
    void aChangedListIsAnAlarm() throws Exception {
        String check = start(user, MethodKind.VAULT_CODE);
        user.change("UPDATE vault.vault SET method_list_check = sha256('TEST')");

        assertRefused(409, "method_list_damaged", user.browser.send(check, TestKeys.CODE_KEY));

        assertEquals(List.of("FAILED", "USED"), user.checks());
        assertEquals("SECURITY_ALARM", user.accessLog().getLast());
    }

    @Test
    void theCheckOfAnotherUserIsTheSameAsNone() throws Exception {
        String foreign = start(user, MethodKind.VAULT_CODE);
        User other = users.add();
        assertEquals(200, other.browser.keepCookie(other.unlock()).statusCode());

        assertRefused(404, "not_found", other.browser.send(foreign, TestKeys.CODE_KEY));

        assertEquals(List.of("STARTED", "USED"), user.checks());
    }

    private static String start(User user, MethodKind kind) throws Exception {
        return made(user.browser.start(PURPOSE, kind, null)).getString("id");
    }
}
