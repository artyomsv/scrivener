package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.service.db.PoolSettings;
import docvault.service.log.LogLines;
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
import java.util.List;
import java.util.logging.Logger;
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

    /**
     * The whole answer, so a new field is seen here. It never holds a secret, a commit, an address
     * or something of a person.
     */
    @Test
    void theAnswerHasOnlyWhatEverybodyMayKnow() throws Exception {
        HttpResponse<String> response = send("GET", PATH);

        assertEquals(200, response.statusCode());
        assertEquals(
                "application/json;charset=UTF-8",
                response.headers().firstValue("Content-Type").orElseThrow());
        assertEquals(
                new JsonObject(
                        """
                        {
                          "appName": "TEST-app",
                          "languages": ["de", "en"],
                          "version": "local",
                          "features": [],
                          "limits": {
                            "fileBytes": 50000000,
                            "filePages": 200,
                            "filesPerUpload": 100,
                            "parallelUploads": 3,
                            "idleSeconds": 900,
                            "totalSeconds": 3600,
                            "warningSeconds": 120
                          }
                        }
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
                "/api/me/",
                "/public-config"
            })
    void noOtherPathAnswers(String path) throws Exception {
        assertEquals(404, send("GET", path).statusCode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
    void nobodyCanChangeIt(String method) throws Exception {
        TestApi api = new TestApi();

        TestApi.assertRefused(
                ErrorCode.METHOD_NOT_ALLOWED, api.send(api.request(method, PATH, "")));
    }

    /** Main does not run in this test, so only the request can end the start. */
    @Test
    void afterARequestTheMessageOfALibraryIsDropped() throws Exception {
        send("GET", PATH);

        List<JsonObject> lines =
                LogLines.of(() -> Logger.getLogger("test.Library").warning("CANARY-message"));

        assertFalse(lines.toString().contains("CANARY-"), lines::toString);
        assertEquals(
                List.of("test.Library"),
                lines.stream()
                        .filter(line -> line.getString("event").equals("library"))
                        .map(line -> line.getString("logger"))
                        .toList());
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
