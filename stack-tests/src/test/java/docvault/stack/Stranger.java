package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.security.GeneralSecurityException;
import java.util.List;

/** Somebody without a login who sends markers to the app and to Keycloak. */
final class Stranger {

    private Stranger() {}

    /** Each request has its markers in another part. */
    static List<Marker> sendMarkers()
            throws IOException, InterruptedException, GeneralSecurityException {
        Marker path = Marker.fresh("path");
        Marker query = Marker.fresh("query");
        Marker header = Marker.fresh("header");
        Marker cookie = Marker.fresh("cookie");
        Marker body = Marker.fresh("body");
        Marker code = Marker.fresh("code");
        Marker person = Marker.fresh("person");
        Marker password = Marker.fresh("password");
        try (HttpClient client = Stack.client()) {
            send(client, to("/" + path.text() + "?a=" + query.text()));
            send(client, to("/api/" + path.text() + "?a=" + query.text()));
            send(
                    client,
                    to("/api/me")
                            .header("X-Canary", header.text())
                            .header("User-Agent", header.text())
                            .header("Cookie", "q_session=" + cookie.text()));
            send(
                    client,
                    to("/api/public-config")
                            .header("X-Docvault-Request", "1")
                            .header("Origin", Stack.APP)
                            .header("Content-Type", "application/json")
                            .POST(BodyPublishers.ofString("{\"" + body.text() + "\": TEST")));
            send(client, to("/api/auth/callback?state=" + code.text() + "&code=" + code.text()));
            String login =
                    "client_id=admin-cli&grant_type=password&username="
                            + URLEncoder.encode(person.text(), UTF_8)
                            + "&password="
                            + URLEncoder.encode(password.text(), UTF_8);
            send(
                    client,
                    request(Stack.REALM + "/protocol/openid-connect/token")
                            .header("Content-Type", "application/x-www-form-urlencoded")
                            .POST(BodyPublishers.ofString(login)));
        }
        return List.of(path, query, header, cookie, body, code, person, password);
    }

    private static void send(HttpClient client, HttpRequest.Builder request)
            throws IOException, InterruptedException {
        int status = client.send(request.build(), BodyHandlers.discarding()).statusCode();
        assertTrue(status < 500, "status " + status);
    }

    private static HttpRequest.Builder to(String path) {
        return request(Stack.APP + path);
    }

    private static HttpRequest.Builder request(String address) {
        return HttpRequest.newBuilder(URI.create(address)).timeout(Stack.LIMIT);
    }
}
