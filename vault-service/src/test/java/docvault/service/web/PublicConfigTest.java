package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
class PublicConfigTest {

    private static final String PATH = "/api/public-config";

    private HttpClient client;

    @BeforeEach
    void trustTheCertificate() {
        String certificate =
                ConfigProvider.getConfig().getValue("docvault.tls.certificate", String.class);
        client = TestCertificate.clientFor(Path.of(certificate));
    }

    /** The whole answer, so a new field is seen here. It never holds a commit or an address. */
    @Test
    void theAnswerHasOnlyNameLanguagesAndVersion() throws Exception {
        HttpResponse<String> response = send("GET", PATH);

        assertEquals(200, response.statusCode());
        assertEquals(
                "application/json;charset=UTF-8",
                response.headers().firstValue("Content-Type").orElseThrow());
        assertEquals(
                new JsonObject(
                        """
                        {"appName": "TEST-app", "languages": ["de", "en"], "version": "local"}
                        """),
                new JsonObject(response.body()));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                PATH + "/",
                PATH + "/TEST-",
                PATH + ".json",
                PATH + ";a=b",
                "/api/PUBLIC-CONFIG",
                "/api/me",
                "/public-config"
            })
    void noOtherPathAnswers(String path) throws Exception {
        assertEquals(404, send("GET", path).statusCode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
    void nobodyCanChangeIt(String method) throws Exception {
        assertEquals(405, send(method, PATH).statusCode());
    }

    private HttpResponse<String> send(String method, String path)
            throws IOException, InterruptedException {
        return client.send(
                HttpRequest.newBuilder(URI.create("https://localhost:8443" + path))
                        .method(method, HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
