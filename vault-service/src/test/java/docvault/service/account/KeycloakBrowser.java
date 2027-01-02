package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.eclipse.microprofile.config.ConfigProvider;

/**
 * A browser at the app and at the login pages of the real Keycloak. TestBrowser is for the
 * TestIssuer. It remembers each secret that it sees, and no message of it names an address, because
 * an address can hold a code or a token.
 */
final class KeycloakBrowser {

    private static final String APP = "https://localhost:8443";
    private static final Duration LIMIT = Duration.ofSeconds(30);
    private static final int LONGEST_WAY = 8;

    /** A shorter value of a cookie is no secret, for example a name of a language. */
    private static final int SHORTEST_SECRET = 16;

    private static final Pattern FORM = Pattern.compile("<form [^>]*action=\"([^\"]+)\"");
    private static final Pattern NEW_KEY =
            Pattern.compile("name=\"totpSecret\" value=\"([^\"]+)\"");
    private static final Pattern SECRET_WORD =
            Pattern.compile("[?&](?:code|id_token_hint)=([^&]+)");

    private final HttpClient client;
    private final Set<String> secrets;

    /** The cookies of the app and those of Keycloak, by the port. */
    private final Map<Integer, Map<String, String>> cookies = new ConcurrentHashMap<>();

    private String page = "";
    private String place = "";

    /** Runs when Keycloak sends the browser back, before the app sees the code. */
    private Runnable atTheCallback = () -> {};

    KeycloakBrowser(HttpClient client, Set<String> secrets) {
        this.client = client;
        this.secrets = secrets;
    }

    /** Another browser with the same cookies, for example the one of a thief. */
    KeycloakBrowser copy() {
        KeycloakBrowser copy = new KeycloakBrowser(client, secrets);
        cookies.forEach((port, known) -> copy.cookies.put(port, new HashMap<>(known)));
        return copy;
    }

    /** A new browser. Its person has given the right password. */
    static KeycloakBrowser atTheSecondFactor(String name, Set<String> secrets)
            throws IOException, InterruptedException {
        KeycloakBrowser browser = afterThePassword(name, secrets);
        assertTrue(browser.asksFor("otp"), "the password alone is not enough");
        return browser;
    }

    static KeycloakBrowser afterThePassword(String name, Set<String> secrets)
            throws IOException, InterruptedException {
        KeycloakBrowser browser =
                new KeycloakBrowser(
                        TestCertificate.clientFor(Path.of(config("docvault.tls.certificate"))),
                        secrets);
        assertFalse(browser.open("/api/auth/login"));
        assertTrue(browser.asksFor("password"));
        assertFalse(
                browser.send(Map.of("username", name, "password", config(TestKeycloak.PASSWORD))));
        return browser;
    }

    private static String config(String name) {
        return ConfigProvider.getConfig().getValue(name, String.class);
    }

    /** The same login at the app, with the requests of {@link TestBrowser}. */
    TestBrowser atTheApp() {
        return TestBrowser.with(cookies.get(URI.create(APP).getPort()));
    }

    void atTheCallback(Runnable step) {
        atTheCallback = step;
    }

    /** The path of the app where the last way has ended. "web" has these pages. */
    String place() {
        return place;
    }

    /** The person stays logged in at Keycloak. */
    void forgetTheApp() {
        cookies.remove(URI.create(APP).getPort());
    }

    /** The app does not know the person then. The vault cookie stays. */
    void forgetTheLoginAtTheApp() {
        cookies.get(URI.create(APP).getPort())
                .keySet()
                .removeIf(name -> name.startsWith("q_session"));
    }

    /** One request to the app, without a redirect. */
    HttpResponse<String> get(String path) throws IOException, InterruptedException {
        URI address = URI.create(APP + path);
        return exchange(HttpRequest.newBuilder(address), address);
    }

    /** The same for something that waited in the page of this login. */
    HttpResponse<String> getFor(String loginMark, String path)
            throws IOException, InterruptedException {
        URI address = URI.create(APP + path);
        return exchange(
                HttpRequest.newBuilder(address).header("X-Docvault-Login", loginMark), address);
    }

    /** One request from our page, without a body. */
    HttpResponse<String> post(String path) throws IOException, InterruptedException {
        URI address = URI.create(APP + path);
        return exchange(
                HttpRequest.newBuilder(address)
                        .header("X-Docvault-Request", "1")
                        .header("Origin", APP)
                        .POST(BodyPublishers.noBody()),
                address);
    }

    /** As the web app sends it. */
    HttpResponse<String> getAsScript(String path) throws IOException, InterruptedException {
        URI address = URI.create(APP + path);
        return exchange(
                HttpRequest.newBuilder(address).header("X-Requested-With", "JavaScript"), address);
    }

    /** Opens a path of the app. True when the way ends at the start page. */
    boolean open(String path) throws IOException, InterruptedException {
        URI address = URI.create(APP + path);
        return follow(HttpRequest.newBuilder(address), address);
    }

    /** Fills the form of this page and sends it. True when the way ends at the start page. */
    boolean send(Map<String, String> fields) throws IOException, InterruptedException {
        Matcher form = FORM.matcher(page);
        if (!form.find()) {
            throw new AssertionError("the page has no form");
        }
        URI address = URI.create(form.group(1).replace("&amp;", "&"));
        String body =
                fields.entrySet().stream()
                        .map(field -> field.getKey() + "=" + encode(field.getValue()))
                        .collect(Collectors.joining("&"));
        return follow(
                HttpRequest.newBuilder(address)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(BodyPublishers.ofString(body)),
                address);
    }

    /** The key of the second factor. The page shows it once, to a person who has none yet. */
    String newKey() {
        Matcher key = NEW_KEY.matcher(page);
        assertTrue(key.find(), "the page does not set up the second factor");
        secrets.add(key.group(1));
        return key.group(1);
    }

    boolean asksFor(String field) {
        return page.contains("name=\"" + field + "\"");
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    /** The service has no start page. "web" has it, so the way ends before it. */
    private boolean follow(HttpRequest.Builder first, URI start)
            throws IOException, InterruptedException {
        HttpRequest.Builder request = first;
        URI address = start;
        place = "";
        for (int step = 0; step < LONGEST_WAY; step++) {
            HttpResponse<String> answer = exchange(request, address);
            page = answer.body();
            if (answer.statusCode() / 100 != 3) {
                return false;
            }
            address = address.resolve(answer.headers().firstValue("Location").orElseThrow());
            Matcher word = SECRET_WORD.matcher(address.toString());
            while (word.find()) {
                secrets.add(word.group(1));
            }
            String target = address.toString().split("\\?", 2)[0];
            if (target.equals(APP + "/") || target.equals(APP + "/welcome")) {
                place = target.substring(APP.length());
                return place.equals("/");
            }
            if (target.equals(APP + "/api/auth/callback")) {
                atTheCallback.run();
            }
            request = HttpRequest.newBuilder(address);
        }
        throw new AssertionError("too many redirects");
    }

    private HttpResponse<String> exchange(HttpRequest.Builder request, URI address)
            throws IOException, InterruptedException {
        Map<String, String> known =
                cookies.computeIfAbsent(address.getPort(), port -> new HashMap<>());
        if (!known.isEmpty()) {
            String header =
                    known.entrySet().stream()
                            .map(cookie -> cookie.getKey() + "=" + cookie.getValue())
                            .collect(Collectors.joining("; "));
            request.header("Cookie", header);
        }
        HttpResponse<String> answer =
                client.send(request.timeout(LIMIT).build(), BodyHandlers.ofString());
        // Keycloak answers at another port, and our log has no line of it.
        if (address.getPort() == URI.create(APP).getPort()) {
            LogLines.answered(answer);
        }
        answer.headers().allValues("Set-Cookie").forEach(cookie -> keep(known, cookie));
        return answer;
    }

    private void keep(Map<String, String> known, String cookie) {
        String pair = cookie.split(";", 2)[0];
        int middle = pair.indexOf('=');
        String name = pair.substring(0, middle);
        String value = pair.substring(middle + 1);
        if (value.isEmpty() || cookie.contains("Max-Age=0")) {
            known.remove(name);
        } else {
            known.put(name, value);
        }
        if (value.length() >= SHORTEST_SECRET) {
            secrets.add(value);
        }
    }
}
