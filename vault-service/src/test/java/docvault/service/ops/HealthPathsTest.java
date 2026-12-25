package docvault.service.ops;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.db.PoolSettings;
import io.quarkus.runtime.configuration.ConfigUtils;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
class HealthPathsTest {

    private static final String HEALTH = "https://localhost:9000";
    private static final String PUBLIC = "https://localhost:8443";

    private HttpClient client;

    @BeforeEach
    void trustTheCertificate() {
        client = TestCertificate.clientFor(Path.of(config("docvault.tls.certificate")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"started", "ready", "live"})
    void theHealthPathsAnswerOnPort9000(String name) throws Exception {
        HttpResponse<String> response = get(HEALTH + "/q/health/" + name);

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"status\": \"UP\""), response::body);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/",
                "/q",
                "/q/health",
                "/q/health/",
                "/q/health/group",
                "/q/health/group/TEST-",
                "/q/health/well",
                "/q/health/live/TEST-",
                "/q/health-ui",
                "/q/openapi",
                "/q/openapi.json",
                "/q/openapi.yaml",
                "/q/swagger-ui",
                "/q/swagger-ui/",
                "/q/swagger-ui/index.html",
                "/q/dev-ui",
                "/q/info",
                "/q/metrics"
            })
    void port9000HasNoOtherPath(String path) throws Exception {
        assertEquals(404, get(HEALTH + path).statusCode());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/",
                "/api",
                "/api/TEST-",
                "/index.html",
                "/q",
                "/q/health",
                "/q/health/started",
                "/q/health/ready",
                "/q/health/live",
                "/q/health-ui",
                "/q/openapi",
                "/q/openapi.json",
                "/q/openapi.yaml",
                "/q/swagger-ui",
                "/q/swagger-ui/",
                "/q/swagger-ui/index.html",
                "/q/dev-ui",
                "/q/info",
                "/q/metrics"
            })
    void thePublicPortAnswersOnly404(String path) throws Exception {
        assertEquals(404, get(PUBLIC + path).statusCode());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "http://localhost:9000/q/health/live",
                "http://localhost:8443/",
                "http://localhost:8080/",
                "http://localhost:8081/"
            })
    void noPortAnswersWithoutTls(String address) {
        assertThrows(IOException.class, () -> get(address));
    }

    /** The tests set the test ports, so this looks at the ports of the images. */
    @Test
    void theImagesUseTheSamePorts() {
        assertEquals("9000", config("quarkus.management.port"));
        assertEquals("8443", config("quarkus.http.ssl-port"));
    }

    @Test
    void theOnlyProfileBlockIsForTests() throws IOException {
        String text;
        try (InputStream file =
                Thread.currentThread()
                        .getContextClassLoader()
                        .getResourceAsStream("application.yml")) {
            text = new String(file.readAllBytes(), StandardCharsets.UTF_8);
        }
        Set<String> profiles =
                Pattern.compile("(?m)^\\s*[\"']?(%[^:\"']+)")
                        .matcher(text)
                        .results()
                        .map((MatchResult match) -> match.group(1))
                        .collect(Collectors.toCollection(TreeSet::new));

        assertEquals(Set.of("%test"), profiles);
    }

    @Test
    void thePluginSetsTheTestProfileAndStartsNoKeycloak() {
        assertEquals("test", System.getProperty("quarkus.test.profile"));
        assertEquals(List.of("test"), ConfigUtils.getProfiles());
        assertEquals("false", System.getProperty("quarkus.keycloak.devservices.enabled"));
    }

    private HttpResponse<String> get(String address) throws IOException, InterruptedException {
        return client.send(
                HttpRequest.newBuilder(URI.create(address)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static String config(String name) {
        return ConfigProvider.getConfig().getValue(name, String.class);
    }
}
