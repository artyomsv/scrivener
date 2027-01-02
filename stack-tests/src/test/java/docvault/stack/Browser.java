package docvault.stack;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** What a person sees during a login. It keeps the cookies of each host, as a browser does. */
final class Browser implements AutoCloseable {

    enum Page {
        PASSWORD,
        SET_UP_OF_SECOND_FACTOR,
        ONE_TIME_CODE,
        START_OF_THE_APP,
        BACK_WITH_A_CODE,
        ANOTHER
    }

    /** An own request of a test has this state. The app would refuse it, so it does not get it. */
    static final String STATE = "TEST-state";

    private static final String CALLBACK = Stack.APP + "/api/auth/callback?";

    private static final Pattern FORM = Pattern.compile("<form [^>]*action=\"([^\"]+)\"");

    private static final Pattern ID = Pattern.compile("\"id\":\"([^\"]+)\"");

    private static final int LONGEST_WAY = 8;

    private HttpClient client = Stack.client();

    private final Map<String, Map<String, String>> cookies = new HashMap<>();

    /** An upload may take longer than another request. */
    private static final Duration LONGEST_UPLOAD = Duration.ofMinutes(3);

    private URI address = URI.create(Stack.REALM);

    private String page = "";

    Browser() throws IOException, GeneralSecurityException {}

    static String form(Map<String, String> fields) {
        return fields.entrySet().stream()
                .map(field -> field.getKey() + "=" + encode(field.getValue()))
                .collect(Collectors.joining("&"));
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    /** Asks Keycloak itself, without the app. */
    Page openKeycloak(String path, Map<String, String> query)
            throws IOException, InterruptedException {
        URI target = URI.create(Stack.REALM + path + "?" + form(query));
        return follow(HttpRequest.newBuilder(target));
    }

    /** Opens a path of the app. The headers are pairs of a name and a value. */
    Page openApp(String path, String... headers) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(Stack.APP + path));
        return follow(headers.length == 0 ? request : request.headers(headers));
    }

    /** Sends a request as a script of our page does. Gives the status. */
    int sendToTheApp(String method, String path, BodyPublisher body, String... headers)
            throws IOException, InterruptedException {
        HttpResponse<String> answer =
                exchange(ofOurPage(method, path, body).headers(headers), Stack.LIMIT);
        page = answer.body();
        return answer.statusCode();
    }

    private static HttpRequest.Builder ofOurPage(String method, String path, BodyPublisher body) {
        return HttpRequest.newBuilder(URI.create(Stack.APP + path))
                .method(method, body)
                .header("X-Docvault-Request", "1")
                .header("Origin", Stack.APP);
    }

    /**
     * Sends a file. Other threads can do the same at this time, so this does not change the page.
     */
    HttpResponse<String> sendFile(String path, BodyPublisher content)
            throws IOException, InterruptedException {
        return exchange(
                ofOurPage("PUT", path, content).header("Content-Type", "application/octet-stream"),
                LONGEST_UPLOAD);
    }

    /** The same for JSON. Each call is a new action. */
    int postToTheApp(String path, String json, String... headers)
            throws IOException, InterruptedException {
        Stream<String> ofEachCall =
                Stream.of(
                        "Content-Type",
                        "application/json",
                        "Idempotency-Key",
                        UUID.randomUUID().toString());
        return sendToTheApp(
                "POST",
                path,
                BodyPublishers.ofString(json),
                Stream.concat(ofEachCall, Stream.of(headers)).toArray(String[]::new));
    }

    /** Opens a file of the app. The caller reads it as slowly as it wants. */
    OpenDownload openFile(String address, String path)
            throws IOException, GeneralSecurityException {
        return new OpenDownload(address, path, cookieHeader(cookiesOfTheApp()));
    }

    /** Sends a file without its length. Gives the head of the answer. */
    String sendAtOnce(String address, String path, byte[] content)
            throws IOException, GeneralSecurityException {
        return OneWrite.put(address, path, cookieHeader(cookiesOfTheApp()), content);
    }

    private static String cookieHeader(Map<String, String> known) {
        return known.entrySet().stream()
                .map(cookie -> cookie.getKey() + "=" + cookie.getValue())
                .collect(Collectors.joining("; "));
    }

    /**
     * The next request gets a new connection. After an answer before the end of a body, nginx says
     * "keep-alive" and then closes the connection. The client of Java does not send a POST again
     * when it meets this end.
     */
    void leaveTheConnection() throws IOException, GeneralSecurityException {
        client.shutdownNow();
        client = Stack.client();
    }

    /** Puts a cookie of before back. */
    void keepForTheApp(String name, String value) {
        cookiesOf(URI.create(Stack.APP)).put(name, value);
    }

    /** The cookies that the app gave to this browser, by their names. */
    Map<String, String> cookiesOfTheApp() {
        synchronized (cookies) {
            return Map.copyOf(cookiesOf(URI.create(Stack.APP)));
        }
    }

    private Map<String, String> cookiesOf(URI target) {
        return cookies.computeIfAbsent(target.getHost(), host -> new LinkedHashMap<>());
    }

    /** Fills the form of this page and sends it. */
    Page send(Map<String, String> fields) throws IOException, InterruptedException {
        String action = group(FORM, page).replace("&amp;", "&");
        return follow(
                HttpRequest.newBuilder(URI.create(action))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(BodyPublishers.ofString(form(fields))));
    }

    /** What the last answer holds. */
    String text() {
        return page;
    }

    /** The first "id" in the last answer of the app. */
    String id() {
        return group(ID, page);
    }

    /** The value of a field that the page brings with it. */
    String field(String name) {
        return group(Pattern.compile("name=\"" + name + "\" value=\"([^\"]+)\""), page);
    }

    /** A word of the address, for example the code that Keycloak gives to the app. */
    String word(String name) {
        return group(Pattern.compile("[?&]" + name + "=([^&]+)"), address.toString());
    }

    private static String group(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) {
            throw new AssertionError("the answer does not have " + pattern);
        }
        return matcher.group(1);
    }

    private Page follow(HttpRequest.Builder first) throws IOException, InterruptedException {
        HttpRequest.Builder request = first;
        for (int step = 0; step < LONGEST_WAY; step++) {
            HttpResponse<String> answer = exchange(request, Stack.LIMIT);
            address = answer.uri();
            page = answer.body();
            if (answer.statusCode() / 100 != 3) {
                return seen(answer.statusCode());
            }
            address = address.resolve(answer.headers().firstValue("Location").orElseThrow());
            if (address.toString().startsWith(CALLBACK) && word("state").equals(STATE)) {
                return Page.BACK_WITH_A_CODE;
            }
            request = HttpRequest.newBuilder(address);
        }
        throw new AssertionError("too many redirects");
    }

    private HttpResponse<String> exchange(HttpRequest.Builder request, Duration limit)
            throws IOException, InterruptedException {
        URI target = request.timeout(limit).build().uri();
        synchronized (cookies) {
            Map<String, String> known = cookiesOf(target);
            if (!known.isEmpty()) {
                request.setHeader("Cookie", cookieHeader(known));
            }
        }
        HttpResponse<String> answer = client.send(request.build(), BodyHandlers.ofString());
        synchronized (cookies) {
            for (String cookie : answer.headers().allValues("Set-Cookie")) {
                keep(cookiesOf(target), cookie);
            }
        }
        return answer;
    }

    private static void keep(Map<String, String> known, String cookie) {
        String pair = cookie.split(";", 2)[0];
        int middle = pair.indexOf('=');
        String value = pair.substring(middle + 1);
        if (value.isEmpty() || cookie.contains("Max-Age=0")) {
            known.remove(pair.substring(0, middle));
        } else {
            known.put(pair.substring(0, middle), value);
        }
    }

    private Page seen(int status) {
        if (status != 200) {
            return Page.ANOTHER;
        }
        if (address.toString().split("\\?", 2)[0].equals(Stack.APP + "/")) {
            return Page.START_OF_THE_APP;
        }
        if (page.contains("name=\"totpSecret\"")) {
            return Page.SET_UP_OF_SECOND_FACTOR;
        }
        if (page.contains("name=\"otp\"")) {
            return Page.ONE_TIME_CODE;
        }
        return page.contains("name=\"password\"") ? Page.PASSWORD : Page.ANOTHER;
    }

    @Override
    public void close() {
        client.close();
    }
}
