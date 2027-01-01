package docvault.service.vault;

import static docvault.service.vault.VaultCall.fromOurPage;
import static docvault.service.vault.VaultCall.made;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.account.TestBrowser;
import docvault.service.vault.UnlockUsers.User;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The requests that delete the account, from one browser. */
record AccountCall(TestBrowser browser) {

    static final String ACCOUNT = "/api/account";
    static final String PATH = ACCOUNT + "/deletion";

    /** The person typed the password so long ago. This browser has no vault cookie. */
    static AccountCall logIn(String user, Duration age) throws IOException, InterruptedException {
        String claims =
                TestBrowser.person(user, "TEST-" + UUID.randomUUID())
                        + ", \"acr\": \"1\", \"auth_time\": "
                        + Instant.now().minus(age).getEpochSecond();
        TestBrowser browser = TestBrowser.open().logIn(claims, "");
        browser.me();
        return new AccountCall(browser);
    }

    static AccountCall withAFreshLogin(String user) throws IOException, InterruptedException {
        return logIn(user, Duration.ZERO);
    }

    /** The browser of this user, whose vault is open. */
    static AccountCall withAnOpenVault(User user) throws Exception {
        assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
        return new AccountCall(user.browser.browser());
    }

    /** The ID of a check that has passed and is not used. */
    String passed(CheckPurpose purpose) throws IOException, InterruptedException {
        UnlockCall call = new UnlockCall(browser);
        String check = made(call.start(purpose, MethodKind.VAULT_CODE, null)).getString("id");
        HttpResponse<String> answer = call.send(check, TestKeys.CODE_KEY);
        assertEquals(200, answer.statusCode(), answer::body);
        return check;
    }

    /** Without a check. */
    HttpResponse<String> delete() throws IOException, InterruptedException {
        return delete(null, UUID.randomUUID().toString());
    }

    HttpResponse<String> delete(String check) throws IOException, InterruptedException {
        return delete(check, UUID.randomUUID().toString());
    }

    /** The check can be null. */
    HttpResponse<String> delete(String check, String key) throws IOException, InterruptedException {
        List<String> headers = new ArrayList<>(fromOurPage());
        headers.addAll(List.of("Idempotency-Key", key));
        if (check != null) {
            headers.addAll(List.of(FreshChecks.HEADER, check));
        }
        return browser.send("POST", PATH, "{}", headers.toArray(String[]::new));
    }

    HttpResponse<String> cancel() throws IOException, InterruptedException {
        return browser.send("DELETE", PATH, "", fromOurPage().toArray(String[]::new));
    }

    JsonObject account() throws IOException, InterruptedException {
        return answerOf(200, browser.get(ACCOUNT));
    }

    static JsonObject answerOf(int status, HttpResponse<String> answer) {
        assertEquals(status, answer.statusCode(), answer::body);
        return new JsonObject(answer.body());
    }

    /** The state of the account and of its deletion, for example "CLOSING PLANNED". */
    static String stateOf(JsonObject account) {
        JsonObject deletion = account.getJsonObject("deletion");
        String state = account.getString("state");
        return deletion == null ? state : state + " " + deletion.getString("state");
    }
}
