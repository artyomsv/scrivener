package docvault.service.period;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.service.account.TestBrowser;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.Arrays;
import java.util.UUID;

/** The requests of one browser for its returns. */
record FilingCall(TestBrowser browser) {

    HttpResponse<String> create(PeriodId period, UUID key)
            throws IOException, InterruptedException {
        String path = "/api/periods/" + period.value() + "/filing";
        return send("POST", path, "{}", "Idempotency-Key", key.toString());
    }

    HttpResponse<String> get(UUID filing) throws IOException, InterruptedException {
        return browser.get(pathOf(filing));
    }

    HttpResponse<String> change(UUID filing, String body) throws IOException, InterruptedException {
        return send("PATCH", pathOf(filing), body);
    }

    HttpResponse<String> set(UUID filing, int version, JsonObject... entries)
            throws IOException, InterruptedException {
        JsonArray set = new JsonArray();
        for (JsonObject entry : entries) {
            set.add(entry);
        }
        return change(filing, new JsonObject().put("version", version).put("set", set).encode());
    }

    private HttpResponse<String> send(String method, String path, String body, String... more)
            throws IOException, InterruptedException {
        String[] headers = {
            "X-Docvault-Request",
            "1",
            "Origin",
            "https://localhost:8443",
            "Content-Type",
            "application/json"
        };
        String[] all = Arrays.copyOf(headers, headers.length + more.length);
        System.arraycopy(more, 0, all, headers.length, more.length);
        return browser.send(method, path, body, all);
    }

    private static String pathOf(UUID filing) {
        return "/api/filings/" + filing;
    }

    static JsonObject money(String fieldId, String amount) {
        return new JsonObject()
                .put("fieldId", fieldId)
                .put("amount", new JsonObject().put("amount", amount).put("currency", "CHF"));
    }

    static JsonObject text(String fieldId, String text) {
        return new JsonObject().put("fieldId", fieldId).put("text", text);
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
