package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.log.LogLines;
import docvault.service.log.SeenLines;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestTokenKey;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.eclipse.microprofile.config.ConfigProvider;

/** A browser with its own cookies. It logs in as a real one does, but at the test issuer. */
public final class TestBrowser {

    private static final String CALLBACK = "/api/auth/callback";
    private static final Pattern STATE = Pattern.compile("[?&]state=([^&]+)");
    private static final Pattern NONCE = Pattern.compile("[?&]nonce=([^&]+)");

    private final HttpClient client;
    private final String address;
    private String cookies = "";
    private String token = "";
    private String idToken = "";

    /** The TestIssuer renews no login. */
    private boolean keepsNewCookies;

    /** The address is only the origin, for example "https://localhost:8443". */
    TestBrowser(HttpClient client, String address) {
        this.client = client;
        this.address = address;
    }

    /** For a test of Quarkus. */
    public static TestBrowser open() {
        String certificate =
                ConfigProvider.getConfig().getValue("docvault.tls.certificate", String.class);
        return new TestBrowser(
                TestCertificate.clientFor(Path.of(certificate)), "https://localhost:8443");
    }

    /**
     * With the cookies of a login at the real Keycloak. It keeps each new one, as a browser does.
     */
    static TestBrowser with(Map<String, String> cookies) {
        TestBrowser browser = open();
        browser.cookies =
                cookies.entrySet().stream()
                        .map(cookie -> cookie.getKey() + "=" + cookie.getValue())
                        .collect(Collectors.joining("; "));
        browser.keepsNewCookies = true;
        return browser;
    }

    /** The claims of a person with the login "sid". */
    public static String person(String sub, String sid) {
        return "\"sub\": \"%s\", \"sid\": \"%s\"".formatted(sub, sid);
    }

    /**
     * The access token always names another person, because only the ID token says who it is. The
     * roles are fields of a JSON list, for example {@code "operator"}.
     */
    public TestBrowser logIn(String idToken, String roles)
            throws IOException, InterruptedException {
        return logInAt("/api/auth/login", idToken, roles);
    }

    /** The same from another start. Only the cookies of the login itself are there after it. */
    public TestBrowser logInAt(String start, String idToken, String roles)
            throws IOException, InterruptedException {
        HttpResponse<String> toKeycloak = get(start);
        assertEquals(302, toKeycloak.statusCode());
        String state = wordOf(toKeycloak, STATE);
        // As Keycloak does it: the first token of a login has the nonce of the request.
        String nonce = ", \"nonce\": \"" + wordOf(toKeycloak, NONCE) + "\"";
        cookies = cookiesOf(toKeycloak);

        String accessToken = person("TEST-other", "TEST-other") + ", " + rolesOf(roles);
        String code = TestTokenKey.code(idToken + nonce, accessToken);
        HttpResponse<String> back;
        SeenLines log = SeenLines.start();
        try {
            back = get(CALLBACK + "?code=" + code + "&state=" + state);
        } finally {
            log.end();
        }

        // Quarkus took both tokens. After a refusal, the browser would be on the start page.
        assertEquals(302, back.statusCode());
        assertEquals(
                address + CALLBACK,
                location(back),
                () -> "The service refused the login: " + log.codesOf("login_refused"));
        cookies = cookiesOf(back);
        this.idToken = idToken;
        return this;
    }

    /**
     * The mark of the login of this browser, as GET /api/me gives it, but without a request.
     * UploadOwnerTest compares both.
     */
    public String loginMark() {
        JsonObject claims = new JsonObject("{" + idToken + "}");
        return LoginMark.of(
                new Login(
                        claims.getString("sub", ""),
                        claims.getString("sid", ""),
                        Instant.EPOCH,
                        false,
                        null,
                        null));
    }

    private static String wordOf(HttpResponse<String> toKeycloak, Pattern word) {
        Matcher found = word.matcher(location(toKeycloak));
        assertTrue(found.find());
        return found.group(1);
    }

    private static String rolesOf(String roles) {
        return "\"realm_access\": {\"roles\": [" + roles + "]}";
    }

    /**
     * Has no cookie, but an access token in the header, as the runner has on its own port. Our test
     * issuer signed the token, and it even names this person.
     */
    public static TestBrowser withToken(String sub, String roles)
            throws IOException, InterruptedException {
        TestBrowser browser = open();
        String issuer = ConfigProvider.getConfig().getValue("docvault.login.url", String.class);
        String claims = person(sub, "TEST-sid") + ", " + rolesOf(roles);
        String code = "code=" + TestTokenKey.code(claims, claims);
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(issuer + "/token"))
                        .POST(HttpRequest.BodyPublishers.ofString(code))
                        .build();
        HttpResponse<String> tokens =
                browser.client.send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, tokens.statusCode());
        browser.token = new JsonObject(tokens.body()).getString("access_token");
        return browser;
    }

    /** Sends this cookie from now on, in the place of an older one with the same name. */
    public void keep(String name, String value) {
        Stream<String> others =
                Arrays.stream(cookies.split("; ", -1))
                        .filter(cookie -> !cookie.startsWith(name + "="));
        cookies =
                Stream.concat(others, Stream.of(name + "=" + value))
                        .collect(Collectors.joining("; "));
    }

    /** For a test that writes a request byte by byte. */
    public String cookies() {
        return cookies;
    }

    /** The value of a cookie that this browser sends. */
    public String cookie(String name) {
        return Arrays.stream(cookies.split("; ", -1))
                .filter(cookie -> cookie.startsWith(name + "="))
                .map(cookie -> cookie.substring(name.length() + 1))
                .findFirst()
                .orElseThrow();
    }

    /** The answer of GET /api/me. */
    public JsonObject me() throws IOException, InterruptedException {
        return new JsonObject(okay(get("/api/me")));
    }

    static String okay(HttpResponse<String> response) {
        assertEquals(200, response.statusCode(), response::body);
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        assertTrue(response.headers().firstValue("X-Request-Id").isPresent());
        return response.body();
    }

    /** The headers are pairs of a name and a value. */
    public HttpResponse<String> get(String path, String... headers)
            throws IOException, InterruptedException {
        return send("GET", path, "", headers);
    }

    public HttpResponse<String> send(String method, String path, String body, String... headers)
            throws IOException, InterruptedException {
        return send(
                method,
                path,
                body.isEmpty()
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body),
                headers);
    }

    /** The same for a body that is no text. */
    public HttpResponse<String> send(
            String method, String path, HttpRequest.BodyPublisher body, String... headers)
            throws IOException, InterruptedException {
        return send(HttpResponse.BodyHandlers.ofString(), method, path, body, headers);
    }

    /** The answer is a file. */
    public HttpResponse<byte[]> download(String path) throws IOException, InterruptedException {
        return send(
                HttpResponse.BodyHandlers.ofByteArray(),
                "GET",
                path,
                HttpRequest.BodyPublishers.noBody());
    }

    private <T> HttpResponse<T> send(
            HttpResponse.BodyHandler<T> answer,
            String method,
            String path,
            HttpRequest.BodyPublisher body,
            String... headers)
            throws IOException, InterruptedException {
        HttpRequest.Builder request =
                HttpRequest.newBuilder(URI.create(address + path)).method(method, body);
        if (!cookies.isEmpty()) {
            request.header("Cookie", cookies);
        }
        if (!token.isEmpty()) {
            request.header("Authorization", "Bearer " + token);
        }
        if (headers.length > 0) {
            request.headers(headers);
        }
        HttpResponse<T> response = LogLines.answered(client.send(request.build(), answer));
        if (keepsNewCookies) {
            response.headers().allValues("Set-Cookie").forEach(this::keepNew);
        }
        return response;
    }

    /** A deleted cookie has no value. */
    private void keepNew(String header) {
        String[] pair = header.split(";", 2)[0].split("=", 2);
        cookies =
                Arrays.stream(cookies.split("; ", -1))
                        .filter(cookie -> !cookie.startsWith(pair[0] + "="))
                        .collect(Collectors.joining("; "));
        if (!pair[1].isEmpty()) {
            keep(pair[0], pair[1]);
        }
    }

    private static String location(HttpResponse<String> response) {
        return response.headers().firstValue("Location").orElseThrow();
    }

    /** A deleted cookie has no value. */
    private static String cookiesOf(HttpResponse<String> response) {
        return response.headers().allValues("Set-Cookie").stream()
                .map(cookie -> cookie.split(";", 2)[0])
                .filter(cookie -> !cookie.endsWith("="))
                .collect(Collectors.joining("; "));
    }
}
