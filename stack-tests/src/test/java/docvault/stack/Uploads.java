package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Announces files and sends them into the open vault, and asks the database about them. */
final class Uploads {

    /** In the name of each file. */
    static final Marker NAME = Marker.fresh("file-name");

    private static final Pattern DOCUMENT = Pattern.compile("\"documentIds\":\\[\"([^\"]+)\"");

    private static final Pattern ID = Pattern.compile("\"id\":\"([^\"]+)\"");

    private static final Pattern LOGIN_MARK = Pattern.compile("\"loginMark\":\"([^\"]+)\"");

    private final Browser browser;

    private final Containers stack;

    Uploads(Browser browser, Containers stack) {
        this.browser = browser;
        this.stack = stack;
    }

    String announce(long size) throws IOException, InterruptedException {
        return announce(NAME.text() + ".pdf", size);
    }

    /**
     * @param name without a sign that JSON writes in another way
     */
    String announce(String name, long size) throws IOException, InterruptedException {
        String json =
                "{\"name\":\"%s\",\"sizeBytes\":%d,\"mediaType\":\"application/pdf\"}"
                        .formatted(name, size);
        browser.openApp("/api/me");
        String owner = found(LOGIN_MARK, browser.text());
        int status = browser.postToTheApp("/api/uploads", json, "X-Docvault-Login", owner);
        assertEquals(201, status, browser::text);
        return found(ID, browser.text());
    }

    HttpResponse<String> put(String id, InputStream content, long size)
            throws IOException, InterruptedException {
        return put(id, BodyPublishers.fromPublisher(withoutLength(content), size));
    }

    /** Without a length, but web has all of it before it sends a byte on. */
    String putAtOnce(String id, InputStream content) throws IOException, GeneralSecurityException {
        return browser.sendAtOnce(
                Connections.addressOfWeb(stack),
                "/api/uploads/" + id + "/content",
                content.readAllBytes());
    }

    static BodyPublisher withoutLength(InputStream content) {
        return BodyPublishers.ofInputStream(() -> content);
    }

    HttpResponse<String> put(String id, BodyPublisher content)
            throws IOException, InterruptedException {
        return browser.sendFile("/api/uploads/" + id + "/content", content);
    }

    static String documentOf(HttpResponse<String> answer) {
        assertEquals(200, answer.statusCode(), answer::body);
        return found(DOCUMENT, answer.body());
    }

    static void assertRefused(int status, String code, HttpResponse<String> answer) {
        assertEquals(status, answer.statusCode(), answer::body);
        assertTrue(answer.body().contains("\"" + code + "\""), answer::body);
    }

    private static String found(Pattern pattern, String text) {
        Matcher found = pattern.matcher(text);
        assertTrue(found.find(), () -> "the answer does not have " + pattern);
        return found.group(1);
    }

    /** The states of all tries of this upload, or nothing before the first bytes. */
    String statesOf(String id) throws IOException {
        return ask("string_agg(state, '+' ORDER BY state)", id);
    }

    /** The names in the storage of the tries that failed. */
    String failedOf(String id) throws IOException {
        return ask("string_agg(object_name::text, ' ')", id, "state = 'DELETE_PENDING'");
    }

    /** As if L18 was over for the tries that failed. */
    void letTheTimePass(String id) throws IOException {
        Docker.ask(
                stack.postgres(),
                "UPDATE vault.stored_object SET delete_after = now() WHERE "
                        + tries(id)
                        + " AND state = 'DELETE_PENDING'");
    }

    private String ask(String value, String id, String... more) throws IOException {
        String rows = more.length == 0 ? tries(id) : tries(id) + " AND " + more[0];
        return Docker.ask(
                stack.postgres(), "SELECT " + value + " FROM vault.stored_object WHERE " + rows);
    }

    private static String tries(String id) {
        return "owner_id = '" + UUID.fromString(id) + "'";
    }

    void waitFor(String id, String states) throws IOException {
        assertTrue(reaches(id, states, Stack.LIMIT), "the file does not get the state " + states);
    }

    /** Each question starts a program, so the loop is no busy one. */
    boolean reaches(String id, String states, Duration limit) throws IOException {
        Instant end = Instant.now().plus(limit);
        while (!statesOf(id).equals(states)) {
            if (Instant.now().isAfter(end)) {
                return false;
            }
        }
        return true;
    }
}
