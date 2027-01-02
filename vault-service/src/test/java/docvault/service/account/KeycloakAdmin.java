package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.ops.TestCertificate;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.eclipse.microprofile.config.ConfigProvider;

/** What an administrator sees in the real Keycloak. The service has a much smaller right. */
final class KeycloakAdmin {

    static final String CLIENT = "TEST-admin";

    private static final Duration LIMIT = Duration.ofSeconds(30);
    private static final String REALMS = "/realms/";

    private final HttpClient client =
            TestCertificate.clientFor(Path.of(config("docvault.tls.certificate")));
    private final String server;
    private final String realm;

    KeycloakAdmin() {
        String login = config("docvault.login.url");
        int place = login.lastIndexOf(REALMS);
        server = login.substring(0, place);
        realm = server + "/admin" + login.substring(place);
    }

    private static String config(String name) {
        return ConfigProvider.getConfig().getValue(name, String.class);
    }

    /** A new person with a made-up name. Gives the user ID. */
    String addPerson() throws IOException, InterruptedException {
        JsonObject person =
                new JsonObject().put("username", "TEST-" + UUID.randomUUID()).put("enabled", true);
        HttpResponse<String> answer =
                send(
                        request("/users")
                                .header("Content-Type", "application/json")
                                .POST(BodyPublishers.ofString(person.encode())));
        assertEquals(201, answer.statusCode());
        String place = answer.headers().firstValue("Location").orElseThrow();
        return place.substring(place.lastIndexOf('/') + 1);
    }

    boolean hasPerson(String sub) throws IOException, InterruptedException {
        int status = send(request("/users/" + sub)).statusCode();
        if (status != 404) {
            assertEquals(200, status);
        }
        return status == 200;
    }

    /** How many login events Keycloak still has for this user ID. */
    int eventsOf(String sub) throws IOException, InterruptedException {
        HttpResponse<String> answer = send(request("/events?user=" + sub));
        assertEquals(200, answer.statusCode());
        return new JsonArray(answer.body()).size();
    }

    private HttpRequest.Builder request(String path) throws IOException, InterruptedException {
        return HttpRequest.newBuilder(URI.create(realm + path))
                .header("Authorization", "Bearer " + token());
    }

    /** It lives one minute, so each question gets a new one. */
    private String token() throws IOException, InterruptedException {
        String form =
                "grant_type=client_credentials&client_id=%s&client_secret=%s"
                        .formatted(CLIENT, config(TestKeycloak.ADMIN));
        URI address = URI.create(server + "/realms/master/protocol/openid-connect/token");
        HttpResponse<String> answer =
                send(
                        HttpRequest.newBuilder(address)
                                .header("Content-Type", "application/x-www-form-urlencoded")
                                .POST(BodyPublishers.ofString(form)));
        assertEquals(200, answer.statusCode());
        return new JsonObject(answer.body()).getString("access_token");
    }

    private HttpResponse<String> send(HttpRequest.Builder request)
            throws IOException, InterruptedException {
        return client.send(request.timeout(LIMIT).build(), BodyHandlers.ofString());
    }
}
