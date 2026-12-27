package docvault.service.document;

import static docvault.service.document.UploadCall.answer;

import docvault.service.account.TestBrowser;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;

/** The four requests of one browser that read uploads and documents. */
public record ReadCall(TestBrowser browser) {

    private static final String DOCUMENTS = "/api/documents";

    /**
     * @param query for example "?limit=1"
     */
    public HttpResponse<String> uploads(String query) throws IOException, InterruptedException {
        return browser.get(UploadCall.PATH + query);
    }

    public HttpResponse<String> upload(UUID id) throws IOException, InterruptedException {
        return browser.get(UploadCall.PATH + "/" + id);
    }

    public HttpResponse<String> document(UUID id) throws IOException, InterruptedException {
        return browser.get(DOCUMENTS + "/" + id);
    }

    public HttpResponse<String> query(String body) throws IOException, InterruptedException {
        return browser.send(
                "POST",
                DOCUMENTS + "/query",
                body,
                "X-Docvault-Request",
                "1",
                "Origin",
                "https://localhost:8443",
                "Content-Type",
                "application/json");
    }

    JsonObject page(int offset, int limit) throws IOException, InterruptedException {
        JsonObject place = new JsonObject().put("offset", offset).put("limit", limit);
        return answer(200, query(place.encode()));
    }

    static List<UUID> idsOf(JsonObject page) {
        return page.getJsonArray("items").stream()
                .map(item -> UUID.fromString(((JsonObject) item).getString("id")))
                .toList();
    }
}
