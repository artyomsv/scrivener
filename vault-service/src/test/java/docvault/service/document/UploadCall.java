package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.service.account.TestBrowser;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.UUID;

/** The announcements of one browser. */
record UploadCall(TestBrowser browser) {

    static final String PATH = "/api/uploads";
    static final String PDF = "application/pdf";

    static JsonObject file(String name, long bytes, String mediaType) {
        return new JsonObject()
                .put("name", name)
                .put("sizeBytes", bytes)
                .put("mediaType", mediaType);
    }

    /** A good file with a new key. */
    HttpResponse<String> announce() throws IOException, InterruptedException {
        return announce(file("TEST-letter.pdf", 1, PDF));
    }

    HttpResponse<String> announce(JsonObject file) throws IOException, InterruptedException {
        return announce(file.encode(), UUID.randomUUID());
    }

    HttpResponse<String> announce(String body, UUID key) throws IOException, InterruptedException {
        return browser.send(
                "POST",
                PATH,
                body,
                "X-Docvault-Request",
                "1",
                "Origin",
                "https://localhost:8443",
                "Content-Type",
                "application/json",
                "Idempotency-Key",
                key.toString());
    }

    static JsonObject answer(int status, HttpResponse<String> answer) {
        assertEquals(status, answer.statusCode(), answer::body);
        return new JsonObject(answer.body());
    }

    static JsonObject assertRefused(int status, String code, HttpResponse<String> answer) {
        JsonObject body = answer(status, answer);
        assertEquals(code, body.getString("code"));
        assertFalse(answer.body().contains("CANARY-"), answer::body);
        return body;
    }
}
