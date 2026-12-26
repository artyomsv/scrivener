package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.account.TestBrowser;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.List;

/** One browser that asks what changed, always from the cursor of its last answer. */
public final class ChangesCall {

    public static final String PATH = "/api/changes";

    /** Sends a GET, for a browser of any kind. */
    @FunctionalInterface
    public interface Get {
        HttpResponse<String> send(String path) throws IOException, InterruptedException;
    }

    private final Get browser;
    private String cursor;

    private ChangesCall(Get browser) {
        this.browser = browser;
    }

    /** The first answer says "reset", and this browser goes on from there. */
    public static ChangesCall startedBy(TestBrowser browser)
            throws IOException, InterruptedException {
        return startedBy(path -> browser.get(path));
    }

    public static ChangesCall startedBy(Get browser) throws IOException, InterruptedException {
        ChangesCall call = new ChangesCall(browser);
        JsonObject first = answer(browser.send(PATH));
        assertEquals(true, first.getBoolean("reset"));
        assertEquals(List.of(), itemsOf(first));
        call.cursor = first.getString("cursor");
        return call;
    }

    public String cursor() {
        return cursor;
    }

    public JsonObject next() throws IOException, InterruptedException {
        JsonObject answer = answer(browser.send(PATH + "?after=" + cursor));
        cursor = answer.getString("cursor");
        return answer;
    }

    /** The items of the next answer, which must go on without a gap. */
    public List<String> nextItems() throws IOException, InterruptedException {
        JsonObject answer = next();
        assertEquals(false, answer.getBoolean("reset"));
        return itemsOf(answer);
    }

    public static JsonObject answer(HttpResponse<String> answer) {
        assertEquals(200, answer.statusCode(), answer::body);
        return new JsonObject(answer.body());
    }

    /** Each as "kind id" or "kind id version". Another field is a fault. */
    public static List<String> itemsOf(JsonObject answer) {
        return answer.getJsonArray("items").stream()
                .map(JsonObject.class::cast)
                .map(ChangesCall::textOf)
                .toList();
    }

    /** The ID in the text of an item. */
    public static String idOf(String item) {
        int start = item.indexOf(" ") + 1;
        return item.substring(start, start + 36);
    }

    private static String textOf(JsonObject item) {
        Integer version = item.getInteger("version");
        assertEquals(version == null ? 2 : 3, item.size(), item::encode);
        String text = item.getString("kind") + " " + item.getString("id");
        return version == null ? text : text + " " + version;
    }
}
