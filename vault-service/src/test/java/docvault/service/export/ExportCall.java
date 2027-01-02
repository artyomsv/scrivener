package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.account.TestBrowser;
import docvault.service.vault.CheckPurpose;
import docvault.service.vault.FreshChecks;
import docvault.service.vault.TestUnlock;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The requests of one browser for an export, and those that end it. */
record ExportCall(TestBrowser browser) {

    static final String PATH = "/api/exports";

    String passed(CheckPurpose purpose) throws IOException, InterruptedException {
        return TestUnlock.passedCheck(browser, purpose);
    }

    /** With a new check of the right purpose. */
    JsonObject started() throws IOException, InterruptedException {
        HttpResponse<String> answer = start(passed(CheckPurpose.EXPORT));
        assertEquals(201, answer.statusCode(), answer::body);
        return new JsonObject(answer.body());
    }

    static ExportId idOf(JsonObject export) {
        return new ExportId(UUID.fromString(export.getString("id")));
    }

    HttpResponse<String> start(String check) throws IOException, InterruptedException {
        return post(PATH, "{}", FreshChecks.HEADER, check);
    }

    HttpResponse<String> startWithoutACheck() throws IOException, InterruptedException {
        return post(PATH, "{}");
    }

    /** The scope is THIS or ALL. */
    void lock(String scope) throws IOException, InterruptedException {
        HttpResponse<String> answer =
                post("/api/vault/lock", new JsonObject().put("scope", scope).encode());
        assertEquals(204, answer.statusCode(), answer::body);
    }

    void logOut() throws IOException, InterruptedException {
        assertEquals(302, browser.get("/api/auth/logout").statusCode());
    }

    /** With a new check, so at once. */
    void deleteTheAccount() throws IOException, InterruptedException {
        HttpResponse<String> answer =
                post(
                        "/api/account/deletion",
                        "{}",
                        FreshChecks.HEADER,
                        passed(CheckPurpose.DELETE_ACCOUNT),
                        "Idempotency-Key",
                        UUID.randomUUID().toString());
        assertEquals(202, answer.statusCode(), answer::body);
    }

    private HttpResponse<String> post(String path, String body, String... more)
            throws IOException, InterruptedException {
        List<String> headers =
                new ArrayList<>(
                        List.of(
                                "X-Docvault-Request",
                                "1",
                                "Origin",
                                "https://localhost:8443",
                                "Content-Type",
                                "application/json"));
        headers.addAll(List.of(more));
        return browser.send("POST", path, body, headers.toArray(String[]::new));
    }

    /** A part that is given by mistake is large, and the report of a test holds its message. */
    static void assertRefused(int status, String code, HttpResponse<String> answer) {
        assertEquals(status, answer.statusCode(), () -> "%.200s".formatted(answer.body()));
        assertEquals(code, new JsonObject(answer.body()).getString("code"));
    }
}
