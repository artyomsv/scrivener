package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.service.account.TestBrowser;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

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
        return announceFor(List.of(browser.loginMark()), body, key);
    }

    /**
     * @param loginMarks one header for each, for the login whose files they are
     */
    HttpResponse<String> announceFor(List<String> loginMarks, String body, UUID key)
            throws IOException, InterruptedException {
        Stream<String> ofOurPage =
                Stream.of(
                        "X-Docvault-Request",
                        "1",
                        "Origin",
                        "https://localhost:8443",
                        "Content-Type",
                        "application/json",
                        "Idempotency-Key",
                        key.toString());
        Stream<String> owners =
                loginMarks.stream().flatMap(mark -> Stream.of("X-Docvault-Login", mark));
        return browser.send(
                "POST", PATH, body, Stream.concat(ofOurPage, owners).toArray(String[]::new));
    }

    /** Announces a PDF of this size. Gives its ID. */
    String announced(long bytes) throws IOException, InterruptedException {
        return answer(201, announce(file("TEST-letter.pdf", bytes, PDF))).getString("id");
    }

    HttpResponse<String> put(String upload, byte[] content)
            throws IOException, InterruptedException {
        return put(upload, BodyPublishers.ofByteArray(content));
    }

    HttpResponse<String> put(String upload, BodyPublisher content)
            throws IOException, InterruptedException {
        return browser.send(
                "PUT",
                contentOf(upload),
                content,
                "X-Docvault-Request",
                "1",
                "Origin",
                "https://localhost:8443",
                "Content-Type",
                "application/octet-stream");
    }

    /**
     * @param record its path with the query
     */
    HttpResponse<String> delete(String record) throws IOException, InterruptedException {
        return browser.send(
                "DELETE",
                record,
                "",
                "X-Docvault-Request",
                "1",
                "Origin",
                "https://localhost:8443");
    }

    HttpResponse<String> deleteDocument(String id, int version, boolean isLast)
            throws IOException, InterruptedException {
        return delete("/api/documents/" + id + "?version=" + version + "&last=" + isLast);
    }

    HttpResponse<String> deleteUpload(String id, int version, int documents)
            throws IOException, InterruptedException {
        return delete(PATH + "/" + id + "?version=" + version + "&documents=" + documents);
    }

    /** A complete upload with one document. Gives its ID. */
    String stored() throws IOException, InterruptedException {
        String id = announced(UploadRows.content().length);
        answer(200, put(id, UploadRows.content()));
        return id;
    }

    static String contentOf(String upload) {
        return PATH + "/" + upload + "/content";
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
