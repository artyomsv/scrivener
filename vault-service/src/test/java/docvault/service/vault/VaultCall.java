package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.service.account.TestBrowser;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Sends the requests of a user to /api/vault. */
final class VaultCall {

    static final String PATH = "/api/vault";

    private VaultCall() {}

    /** A new login. The name and the email may be in no answer of these paths and in no log. */
    static TestBrowser logIn(String user) throws Exception {
        String claims =
                TestBrowser.person(user, "TEST-" + UUID.randomUUID())
                        + ", \"name\": \"CANARY-name\", \"email\": \"CANARY@example.invalid\"";
        return TestBrowser.open().logIn(claims, "");
    }

    static HttpResponse<String> postBy(TestBrowser from, String body)
            throws IOException, InterruptedException {
        return postBy(from, body, UUID.randomUUID().toString());
    }

    static HttpResponse<String> postBy(TestBrowser from, String body, String key)
            throws IOException, InterruptedException {
        return postTo(from, PATH, body, key);
    }

    static HttpResponse<String> postTo(TestBrowser from, String path, String body, String key)
            throws IOException, InterruptedException {
        List<String> headers = new ArrayList<>(fromOurPage());
        headers.addAll(List.of("Idempotency-Key", key));
        return from.send("POST", path, body, headers.toArray(String[]::new));
    }

    static List<String> fromOurPage() {
        return List.of(
                "X-Docvault-Request",
                "1",
                "Origin",
                "https://localhost:8443",
                "Content-Type",
                "application/json");
    }

    static JsonObject made(HttpResponse<String> answer) {
        assertEquals(201, answer.statusCode(), answer::body);
        return new JsonObject(answer.body());
    }

    static JsonObject read(TestBrowser from) throws IOException, InterruptedException {
        HttpResponse<String> answer = from.get(PATH);
        assertEquals(200, answer.statusCode(), answer::body);
        return new JsonObject(answer.body());
    }

    static void assertRefused(int status, String code, HttpResponse<String> answer) {
        assertEquals(status, answer.statusCode(), answer::body);
        assertEquals(code, new JsonObject(answer.body()).getString("code"));
        assertFalse(answer.body().contains("CANARY-"), answer::body);
    }
}
