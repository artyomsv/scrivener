package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"NFR-62", "NFR-68"})
class ErrorMapperTest {

    private TestApi api;

    @BeforeEach
    void connect() {
        api = new TestApi();
    }

    @ParameterizedTest
    @EnumSource
    void eachCodeHasItsStatusAndAllHeaders(ErrorCode code) throws Exception {
        HttpResponse<String> response = api.get("/api/test/codes/" + code.name());

        TestApi.assertRefused(code, response);
        assertEquals(
                code.usualWait().map(wait -> Long.toString(wait.toSeconds())),
                response.headers().firstValue("Retry-After"));
    }

    @Test
    void aRefusalCanNameItsWaitingTime() throws Exception {
        HttpResponse<String> response = api.get("/api/test/waits");

        TestApi.assertRefused(ErrorCode.TOO_MANY_REQUESTS, response);
        assertEquals("600", TestApi.header(response, "Retry-After"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/api/CANARY-path",
                "/api/test/CANARY-path",
                "/api/test/records/CANARY-id",
                "/api/test/records/00000000-0000-4000-8000-00000000000g"
            })
    void anUnknownPathAndABadIdAreNotFound(String path) throws Exception {
        TestApi.assertRefused(ErrorCode.NOT_FOUND, api.get(path));
    }

    @Test
    void outsideOfTheApiNothingAnswersWithABody() throws Exception {
        HttpResponse<String> response = api.get("/CANARY-path");

        assertEquals(404, response.statusCode());
        assertEquals("", response.body());
        TestApi.assertHeaders(response);
    }

    @Test
    void aGoodAnswerHasTheHeadersToo() throws Exception {
        HttpResponse<String> response =
                api.get("/api/test/records/00000000-0000-4000-8000-000000000000");

        assertEquals(200, response.statusCode(), response::body);
        TestApi.assertHeaders(response);
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "OPTIONS", "CANARY-METHOD"})
    void anotherMethodIsRefused(String method) throws Exception {
        TestApi.assertRefused(
                ErrorCode.METHOD_NOT_ALLOWED,
                api.send(api.request(method, "/api/public-config", "")));
    }

    @Test
    void aWrongTypeOfTheBodyOrOfTheAnswerIsRefused() throws Exception {
        TestApi.assertRefused(
                ErrorCode.MEDIA_TYPE_REFUSED,
                api.send(
                        api.request("POST", "/api/test/bodies", "{}")
                                .header("Content-Type", "text/plain")));
        TestApi.assertRefused(
                ErrorCode.MALFORMED_REQUEST,
                api.send(
                        api.request("GET", "/api/public-config", "")
                                .header("Accept", "image/png")));
    }

    /** One fault comes from a resource, the other from a handler that no resource knows. */
    @ParameterizedTest
    @ValueSource(strings = {"/api/test/failures", TestPaths.FAILS_IN_THE_ROUTER})
    void ourOwnFaultShowsNoTextInTheAnswerAndInTheLog(String path) {
        AtomicReference<HttpResponse<String>> answer = new AtomicReference<>();

        List<JsonObject> lines = LogLines.of(() -> answer.set(getOrStop(path)));

        TestApi.assertRefused(ErrorCode.INTERNAL_ERROR, answer.get());
        assertFalse(lines.toString().contains("CANARY-"), lines::toString);
        List<JsonObject> failed =
                lines.stream()
                        .filter(line -> line.getString("event").equals("request_failed"))
                        .toList();
        assertEquals(1, failed.size(), lines::toString);
        JsonObject line = failed.getFirst();
        assertEquals(TestApi.header(answer.get(), "X-Request-Id"), line.getString("requestId"));
        assertEquals("none", line.getString("route"));
        assertEquals("java.lang.IllegalStateException", line.getString("errorClass"));
    }

    private HttpResponse<String> getOrStop(String path) {
        try {
            return api.get(path);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
