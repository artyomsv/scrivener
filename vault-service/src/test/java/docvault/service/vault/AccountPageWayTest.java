package docvault.service.vault;

import static docvault.service.vault.AccountCall.answerOf;
import static docvault.service.vault.AccountCall.stateOf;
import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The whole way of the page P27 over HTTP, in the order of its requests (docs/spec/08, section 12).
 * No browser test can do this yet: a finished program does not start with the flag on.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("FR-16")
class AccountPageWayTest {

    private static final Duration OLD = Duration.ofMinutes(6);

    @Inject OpenVaults vaults;

    /** The person has lost each key, asks with an old login, logs in again, and then cancels. */
    @Test
    void withoutAKeyTheAccountClosesAndACancelBringsItBack() throws Exception {
        try (TestFlag _ = TestFlag.on(Features.ACCOUNT_DELETION);
                UnlockUsers users = new UnlockUsers()) {
            User user = users.add();
            AccountCall before = AccountCall.logIn(user.sub, OLD);
            assertState("ACTIVE", "LOCKED", before);
            assertRefused(403, "fresh_login_required", before.delete());
            assertState("ACTIVE", "LOCKED", before);

            // "Log in again" gives the browser a new login. The page then sends a new key.
            AccountCall page = AccountCall.withAFreshLogin(user.sub);
            String key = UUID.randomUUID().toString();
            JsonObject planned = answerOf(202, page.delete(null, key));

            assertEquals("CLOSING PLANNED", stateOf(planned));
            assertState("CLOSING PLANNED", "CLOSING", page);
            assertRefused(409, "account_closing", page.browser().get("/api/vault"));
            // The first answer was lost, and the browser sends the same request again.
            assertEquals(planned, answerOf(202, page.delete(null, key)));

            assertEquals("ACTIVE", stateOf(answerOf(200, page.cancel())));
            assertState("ACTIVE", "LOCKED", page);
            assertTheKeyStillOpens(page);
        } finally {
            TestPlaces.free(vaults);
        }
    }

    /** The deletion starts in the moment of the cancel. The page reads the account after it. */
    @Test
    void withAKeyTheDeletionRunsAndNoCancelStopsIt() throws Exception {
        try (TestFlag _ = TestFlag.on(Features.ACCOUNT_DELETION);
                UnlockUsers users = new UnlockUsers()) {
            AccountCall page = AccountCall.withAnOpenVault(users.add());
            assertState("ACTIVE", "OPEN", page);

            String check = page.passed(CheckPurpose.DELETE_ACCOUNT);
            assertEquals("CLOSING RUNNING", stateOf(answerOf(202, page.delete(check))));

            assertRefused(409, "state_conflict", page.cancel());
            assertState("CLOSING RUNNING", "CLOSING", page);
        } finally {
            TestPlaces.free(vaults);
        }
    }

    /** With the flag off, the page reads this list and shows no button. */
    @Test
    void thePublicFactsNameTheFlagOnlyWhileItIsOn() throws Exception {
        try (UnlockUsers users = new UnlockUsers()) {
            AccountCall page = AccountCall.withAFreshLogin(users.users.add());
            assertEquals(List.of(), flagsOf(page));
            try (TestFlag _ = TestFlag.on(Features.ACCOUNT_DELETION)) {
                assertEquals(List.of("account-deletion"), flagsOf(page));
            }
        }
    }

    private static List<?> flagsOf(AccountCall page) throws IOException, InterruptedException {
        JsonObject facts = answerOf(200, page.browser().get("/api/public-config"));
        return facts.getJsonArray("features").getList();
    }

    private static void assertState(String account, String appState, AccountCall page)
            throws IOException, InterruptedException {
        assertEquals(account, stateOf(page.account()));
        assertEquals(appState, page.browser().me().getString("appState"));
    }

    private static void assertTheKeyStillOpens(AccountCall page) throws Exception {
        UnlockCall call = new UnlockCall(page.browser());
        HttpResponse<String> answer = call.unlock(MethodKind.VAULT_CODE, TestKeys.CODE_KEY);
        assertEquals(200, call.keepCookie(answer).statusCode(), answer::body);
        assertState("ACTIVE", "OPEN", page);
        assertEquals(200, page.browser().get("/api/vault").statusCode());
    }
}
