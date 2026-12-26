package docvault.service.vault;

import static docvault.service.vault.VaultCall.fromOurPage;
import static docvault.service.vault.VaultCall.made;

import docvault.service.account.TestBrowser;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The two requests of an unlock, from one browser. */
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
        String body =
                new JsonObject().put("purpose", "UNLOCK").put("methodKind", kind.name()).encode();
        String[] headers = fromOurPage().toArray(String[]::new);
        return made(browser.send("POST", PATH, body, headers)).getString("id");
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

    static List<String> vaultCookies(HttpResponse<String> answer) {
        return answer.headers().allValues("Set-Cookie").stream()
                .filter(cookie -> cookie.startsWith("__Host-docvault="))
                .toList();
    }
}
