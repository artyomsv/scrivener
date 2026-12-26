package docvault.service.period;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.UUID;

/** The requests of one browser for its years. */
record PeriodCall(FilingCall call) {

    private static final String PATH = "/api/periods";

    HttpResponse<String> create(int year, String packId) throws IOException, InterruptedException {
        return create(UUID.randomUUID(), body(year, packId));
    }

    HttpResponse<String> create(UUID key, String body) throws IOException, InterruptedException {
        return call.send("POST", PATH, body, "Idempotency-Key", key.toString());
    }

    HttpResponse<String> get(String id) throws IOException, InterruptedException {
        return call.browser().get(PATH + "/" + id);
    }

    HttpResponse<String> getAll(String query) throws IOException, InterruptedException {
        return call.browser().get(PATH + query);
    }

    JsonArray all() throws IOException, InterruptedException {
        return FilingCall.answer(200, getAll("")).getJsonArray("items");
    }

    static String body(int year, String packId) {
        return new JsonObject().put("year", year).put("packId", packId).encode();
    }
}
