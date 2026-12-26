package docvault.service.session;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.account.TestBrowser;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/** The requests of one browser to {@link SessionProbe}. */
final class SessionCall {

    static final String AGENT =
            "CANARY-agent (Linux; Android 0; TEST-phone) Mobile CANARY-more-of-the-agent";

    private static final String NAME = "__Host-docvault";

    private final TestBrowser browser;

    private SessionCall(TestBrowser browser) {
        this.browser = browser;
    }

    /** A login that is as old as this. */
    static SessionCall of(String user, Duration age) throws IOException, InterruptedException {
        return of(user, Instant.now().minus(age).getEpochSecond());
    }

    static SessionCall of(String user, long authTime) throws IOException, InterruptedException {
        String claims =
                TestBrowser.person(user, "TEST-" + UUID.randomUUID())
                        + ", \"auth_time\": "
                        + authTime;
        return new SessionCall(TestBrowser.open().logIn(claims, ""));
    }

    HttpResponse<String> start() throws IOException, InterruptedException {
        return startAs(AGENT);
    }

    /** With this user agent, from which the service takes the device type. */
    HttpResponse<String> startAs(String agent) throws IOException, InterruptedException {
        return browser.send(
                "POST",
                SessionProbe.PATH,
                "",
                "X-Docvault-Request",
                "1",
                "Origin",
                "https://localhost:8443",
                "User-Agent",
                agent);
    }

    /** Locks as the page does. A browser drops its cookie then, and this one still sends it. */
    HttpResponse<String> lock(String scope) throws IOException, InterruptedException {
        return send("/api/vault/lock", new JsonObject().put("scope", scope).encode());
    }

    /** The button "Stay open". */
    HttpResponse<String> stayOpen() throws IOException, InterruptedException {
        return browser.send(
                "POST",
                "/api/vault/activity",
                "{}",
                "X-Docvault-Request",
                "1",
                "Origin",
                "https://localhost:8443",
                "Content-Type",
                "application/json",
                "X-Docvault-Activity",
                "user");
    }

    /** Ends one session of the list. */
    HttpResponse<String> end(UUID session) throws IOException, InterruptedException {
        return browser.send(
                "DELETE",
                "/api/vault/sessions/" + session,
                "",
                "X-Docvault-Request",
                "1",
                "Origin",
                "https://localhost:8443");
    }

    /** A POST from our page. */
    HttpResponse<String> send(String path, String body) throws IOException, InterruptedException {
        return browser.send(
                "POST",
                path,
                body,
                "X-Docvault-Request",
                "1",
                "Origin",
                "https://localhost:8443",
                "Content-Type",
                "application/json");
    }

    /** For a place that permits no checked exception. */
    HttpResponse<String> startOrStop() {
        try {
            return start();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** The value of the new cookie, which this browser sends from now on. */
    String startAndKeep() throws IOException, InterruptedException {
        String value = valueOf(started(start()));
        keep(value);
        return value;
    }

    /** The body of a good answer. */
    static String okay(HttpResponse<String> answer) {
        assertEquals(200, answer.statusCode(), answer::body);
        return answer.body();
    }

    static HttpResponse<String> started(HttpResponse<String> answer) {
        assertEquals(200, answer.statusCode(), answer::body);
        assertEquals("TEST-started", answer.body());
        return answer;
    }

    /** Sends this value from now on, as a browser with the cookie of somebody else. */
    void keep(String value) {
        browser.keep(NAME, value);
    }

    HttpResponse<String> get(String path, String... headers)
            throws IOException, InterruptedException {
        return browser.get(path, headers);
    }

    JsonObject me() throws IOException, InterruptedException {
        return browser.me();
    }

    /** The whole lines "Set-Cookie" for the vault. */
    static List<String> vaultCookies(HttpResponse<String> answer) {
        return answer.headers().allValues("Set-Cookie").stream()
                .filter(cookie -> cookie.startsWith(NAME + "="))
                .toList();
    }

    static String valueOf(HttpResponse<String> answer) {
        List<String> cookies = vaultCookies(answer);
        assertEquals(1, cookies.size());
        return cookies.getFirst().split(";", 2)[0].substring(NAME.length() + 1);
    }

    static byte[] secretOf(String value) {
        return Base64.getUrlDecoder().decode(value);
    }
}
