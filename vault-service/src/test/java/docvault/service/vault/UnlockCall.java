package docvault.service.vault;

import static docvault.service.vault.VaultCall.fromOurPage;
import static docvault.service.vault.VaultCall.made;
import static docvault.service.vault.VaultCall.postTo;

import docvault.service.account.TestBrowser;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The requests with an unlock key, and those before it, from one browser. */
record UnlockCall(TestBrowser browser) {

    private static final String PATH = "/api/vault/checks";

    /** A new login of this user, with the time when the person typed the password. */
    static UnlockCall logIn(String user, Instant at) throws IOException, InterruptedException {
        String claims =
                TestBrowser.person(user, "TEST-" + UUID.randomUUID())
                        + ", \"auth_time\": "
                        + at.getEpochSecond();
        TestBrowser browser = TestBrowser.open().logIn(claims, "");
        browser.me();
        return new UnlockCall(browser);
    }

    String start(MethodKind kind) throws IOException, InterruptedException {
        return made(startWith(bodyOf(CheckPurpose.UNLOCK, kind))).getString("id");
    }

    /** Starts a check that names its method. */
    HttpResponse<String> start(CheckPurpose purpose, MethodKind kind, String method)
            throws IOException, InterruptedException {
        return startWith(bodyOf(purpose, kind).put("methodId", method));
    }

    private static JsonObject bodyOf(CheckPurpose purpose, MethodKind kind) {
        return new JsonObject().put("purpose", purpose.name()).put("methodKind", kind.name());
    }

    /** For a vault that gives no check. */
    HttpResponse<String> tryToStart(MethodKind kind) throws IOException, InterruptedException {
        return startWith(bodyOf(CheckPurpose.UNLOCK, kind));
    }

    private HttpResponse<String> startWith(JsonObject body)
            throws IOException, InterruptedException {
        return browser.send("POST", PATH, body.encode(), fromOurPage().toArray(String[]::new));
    }

    /** A new method in the set-up. Gives its ID. */
    String addMethod(MethodKind kind) throws IOException, InterruptedException {
        String body = new JsonObject().put("kind", kind.name()).encode();
        String key = UUID.randomUUID().toString();
        return made(postTo(browser, "/api/vault/methods", body, key)).getString("id");
    }

    /** Sends the unlock key of a new check for this method. The browser keeps a vault cookie. */
    HttpResponse<String> enrol(MethodKind kind, String method, String key)
            throws IOException, InterruptedException {
        String check = made(start(CheckPurpose.ENROL_METHOD, kind, method)).getString("id");
        return keepCookie(send(check, key));
    }

    /** The second use of the same key, as the person enters the saved code again. */
    HttpResponse<String> test(MethodKind kind, String method, String key)
            throws IOException, InterruptedException {
        String check = made(start(CheckPurpose.TEST_METHOD, kind, method)).getString("id");
        return send(check, key);
    }

    HttpResponse<String> keepCookie(HttpResponse<String> answer) {
        for (String cookie : vaultCookies(answer)) {
            browser.keep("__Host-docvault", cookie.split(";", 2)[0].split("=", 2)[1]);
        }
        return answer;
    }

    HttpResponse<String> send(String check, String key) throws IOException, InterruptedException {
        return send(check, key, "application/octet-stream");
    }

    HttpResponse<String> send(String check, String key, String type)
            throws IOException, InterruptedException {
        return browser.send(
                "PUT",
                PATH + "/" + check + "/unlock-key",
                key,
                "X-Docvault-Request",
                "1",
                "Origin",
                "https://localhost:8443",
                "Content-Type",
                type);
    }

    HttpResponse<String> unlock(MethodKind kind, String key)
            throws IOException, InterruptedException {
        return send(start(kind), key);
    }

    /** Locks the vault in this browser. */
    HttpResponse<String> lock() throws IOException, InterruptedException {
        return browser.send(
                "POST",
                "/api/vault/lock",
                new JsonObject().put("scope", LockScope.THIS.name()).encode(),
                fromOurPage().toArray(String[]::new));
    }

    static List<String> vaultCookies(HttpResponse<String> answer) {
        return answer.headers().allValues("Set-Cookie").stream()
                .filter(cookie -> cookie.startsWith("__Host-docvault="))
                .toList();
    }
}
