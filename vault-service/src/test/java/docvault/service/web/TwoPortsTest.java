package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import javax.net.ssl.SSLException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-ISO-09: the internal port has only the eight paths of README, section 8.7, and the public port
 * has none of them. No token is accepted yet, so each caller is refused. The parts of this test
 * with a good token come with the checks of the callers.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"NFR-07", "NFR-26"})
class TwoPortsTest {

    private static final int INTERNAL = 8444;
    private static final String JOB =
            "/internal/jobs/00000000-0000-4000-8000-000000000001/attempts/1/";

    private TestApi api;

    @BeforeEach
    void connect() {
        api = new TestApi();
    }

    @ParameterizedTest
    @CsvSource({
        "POST, /internal/jobs/claim, LOGIN_REQUIRED",
        "POST, " + JOB + "heartbeat, LOGIN_REQUIRED",
        "POST, " + JOB + "end, LOGIN_REQUIRED",
        "POST, /internal/runners/heartbeat, LOGIN_REQUIRED",
        "POST, /job/v1/key, JOB_TOKEN_INVALID",
        "GET, /job/v1/inputs/0, JOB_TOKEN_INVALID",
        "PUT, /job/v1/outputs/41, JOB_TOKEN_INVALID",
        "POST, /job/v1/result, JOB_TOKEN_INVALID"
    })
    void aPathOfTheInternalPortRefusesEachCallerAndIsNotOnThePublicPort(
            String method, String path, ErrorCode code) throws Exception {
        TestApi.assertRefused(code, api.send(request(INTERNAL, method, path)));
        TestApi.assertRefused(
                code,
                api.send(
                        request(INTERNAL, method, path)
                                .header("Authorization", "Bearer CANARY-token")
                                .header("Cookie", "q_session=CANARY-cookie")));

        assertNothingIsThere(api.send(request(TestApi.PORT, method, path)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/",
                "/api/public-config",
                "/api/me",
                "/internal",
                "/job",
                "/ai/v1/chat/completions",
                "/q/health/ready",
                "/q/metrics",
                "/q/openapi",
                "/q/swagger-ui/",
                "//internal/jobs/claim"
            })
    void anotherPathIsNotOnTheInternalPort(String path) throws Exception {
        assertNothingIsThere(api.send(request(INTERNAL, "GET", path)));
        assertNothingIsThere(api.send(request(INTERNAL, "POST", path)));
    }

    /** The path is compared as it came. An encoded or a similar one is another path. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "/internal/jobs",
                "/internal/jobs/claim/",
                "/internal/jobs/claim;a=b",
                "/internal/jobs/clai%6D",
                "/internal/JOBS/claim",
                "/internal/runners/../jobs/claim",
                "/internal/%2e%2e/api/public-config",
                "/internal/jobs/CANARY-id/attempts/1/end",
                JOB + "CANARY-path",
                "/internal/jobs/00000000-0000-4000-8000-000000000001/attempts/0/end",
                "/internal/jobs/00000000-0000-4000-8000-000000000001/attempts/-1/end",
                "/job/v1/inputs/01",
                "/job/v1/inputs/1000",
                "/job/v2/key"
            })
    void aSimilarPathIsNotFound(String path) throws Exception {
        TestApi.assertRefused(ErrorCode.NOT_FOUND, api.send(request(INTERNAL, "POST", path)));
    }

    @ParameterizedTest
    @CsvSource({
        "GET, /internal/jobs/claim",
        "OPTIONS, /internal/jobs/claim",
        "PUT, /job/v1/key",
        "POST, /job/v1/inputs/0",
        "GET, /job/v1/outputs/1",
        "CANARY-METHOD, /job/v1/result"
    })
    void anotherMethodIsRefused(String method, String path) throws Exception {
        TestApi.assertRefused(
                ErrorCode.METHOD_NOT_ALLOWED, api.send(request(INTERNAL, method, path)));
    }

    @Test
    void noPathHasAQuery() throws Exception {
        TestApi.assertRefused(
                ErrorCode.MALFORMED_REQUEST,
                api.send(request(INTERNAL, "POST", "/internal/jobs/claim?CANARY-a=b")));
    }

    /** The connection still works after a refused body, so a runner needs no new one. */
    @Test
    void aSmallBodyOfARefusedCallerIsDropped() throws Exception {
        for (int call = 0; call < 3; call++) {
            TestApi.assertRefused(
                    ErrorCode.LOGIN_REQUIRED,
                    api.send(
                            HttpRequest.newBuilder(address(INTERNAL, "/internal/jobs/claim"))
                                    .POST(BodyPublishers.ofString("CANARY-".repeat(1000)))));
        }
    }

    @Test
    void theInternalPortDoesNotAnswerWithoutTls() {
        URI address = URI.create("http://localhost:" + INTERNAL + "/internal/jobs/claim");

        assertThrows(IOException.class, () -> api.send(HttpRequest.newBuilder(address)));
    }

    @Test
    void aClientWithAnotherCaRefusesTheInternalPort() throws Exception {
        TestCertificate other = new TestCertificate();
        other.start();
        try (HttpClient client = TestCertificate.clientFor(other.certificate())) {
            HttpRequest request = request(INTERNAL, "POST", "/internal/jobs/claim").build();

            assertThrows(
                    SSLException.class,
                    () -> client.send(request, HttpResponse.BodyHandlers.discarding()));
        } finally {
            other.stop();
        }
    }

    private static void assertNothingIsThere(HttpResponse<String> response) {
        assertEquals(404, response.statusCode());
        assertEquals("", response.body());
        TestApi.assertHeaders(response);
    }

    private static HttpRequest.Builder request(int port, String method, String path) {
        return HttpRequest.newBuilder(address(port, path)).method(method, BodyPublishers.noBody());
    }

    private static URI address(int port, String path) {
        return URI.create("https://localhost:" + port + path);
    }
}
