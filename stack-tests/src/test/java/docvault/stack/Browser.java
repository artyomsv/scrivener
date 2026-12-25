package docvault.stack;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** What a person sees on the login pages of Keycloak. It keeps cookies, as a browser does. */
final class Browser implements AutoCloseable {

    enum Page {
        PASSWORD,
        SET_UP_OF_SECOND_FACTOR,
        ONE_TIME_CODE,
        BACK_AT_THE_APP,
        ANOTHER
    }

    private static final String CALLBACK = Stack.APP + "/api/auth/callback?";

    private static final Pattern FORM = Pattern.compile("<form [^>]*action=\"([^\"]+)\"");

    private static final int LONGEST_WAY = 5;

    private final HttpClient client = Stack.client();

    private final Map<String, String> cookies = new LinkedHashMap<>();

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

    Page open(String path, Map<String, String> query) throws IOException, InterruptedException {
        URI target = URI.create(Stack.REALM + path + "?" + form(query));
        return follow(HttpRequest.newBuilder(target));
    }

    /** Fills the form of this page and sends it. */
    Page send(Map<String, String> fields) throws IOException, InterruptedException {
        String action = group(FORM, page).replace("&amp;", "&");
        return follow(
                HttpRequest.newBuilder(URI.create(action))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(BodyPublishers.ofString(form(fields))));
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

    /** It stops before the callback, because the app does not have it yet. */
    private Page follow(HttpRequest.Builder first) throws IOException, InterruptedException {
        HttpRequest.Builder request = first;
        for (int step = 0; step < LONGEST_WAY; step++) {
            HttpResponse<String> answer = exchange(request);
            page = answer.body();
            if (answer.statusCode() / 100 != 3) {
                return seen(answer.statusCode());
            }
            address = answer.uri().resolve(answer.headers().firstValue("Location").orElseThrow());
            if (address.toString().startsWith(CALLBACK)) {
                return Page.BACK_AT_THE_APP;
            }
            request = HttpRequest.newBuilder(address);
        }
        throw new AssertionError("too many redirects");
    }

    private HttpResponse<String> exchange(HttpRequest.Builder request)
            throws IOException, InterruptedException {
        if (!cookies.isEmpty()) {
            String header =
                    cookies.entrySet().stream()
                            .map(cookie -> cookie.getKey() + "=" + cookie.getValue())
                            .collect(Collectors.joining("; "));
            request.setHeader("Cookie", header);
        }
        HttpResponse<String> answer =
                client.send(request.timeout(Stack.LIMIT).build(), BodyHandlers.ofString());
        for (String cookie : answer.headers().allValues("Set-Cookie")) {
            keep(cookie);
        }
        return answer;
    }

    private void keep(String cookie) {
        String pair = cookie.split(";", 2)[0];
        int middle = pair.indexOf('=');
        String value = pair.substring(middle + 1);
        if (value.isEmpty() || cookie.contains("Max-Age=0")) {
            cookies.remove(pair.substring(0, middle));
        } else {
            cookies.put(pair.substring(0, middle), value);
        }
    }

    private Page seen(int status) {
        if (status != 200) {
            return Page.ANOTHER;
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
