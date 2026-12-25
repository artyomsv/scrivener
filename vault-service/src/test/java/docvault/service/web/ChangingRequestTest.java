package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The CSRF rule at the running service. CsrfFilterTest has each case of the table. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("NFR-17")
class ChangingRequestTest {

    private static final String BODIES = "/api/test/bodies";
    private static final String JSON = "Content-Type: application/json";
    private static final String MARK = "X-Docvault-Request";
    private static final String FOREIGN = "https://canary.localhost";

    private static final int LIMIT = 1024 * 1024;

    @Inject TestPaths paths;

    private TestApi api;

    @BeforeEach
    void connect() {
        api = new TestApi();
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
    void aRequestOfTheAppIsTaken(String method) throws Exception {
        int before = paths.changes();

        HttpResponse<String> response = api.send(api.request(method, TestPaths.CHANGES, "TEST-"));

        assertEquals(204, response.statusCode(), response::body);
        assertEquals(before + 1, paths.changes());
    }

    private static Stream<Arguments> refused() {
        List<List<String>> headers =
                List.of(
                        List.of("Origin", TestApi.ORIGIN, "Sec-Fetch-Site", "same-origin"),
                        List.of(MARK, "0", "Origin", TestApi.ORIGIN),
                        List.of(MARK, "1", "Origin", FOREIGN),
                        List.of(MARK, "1", "Origin", "null"),
                        List.of(MARK, "1", "Sec-Fetch-Site", "cross-site"),
                        List.of(MARK, "1", "Sec-Fetch-Site", "same-site"),
                        List.of(MARK, "1", "Origin", TestApi.ORIGIN, "Origin", FOREIGN),
                        List.of(MARK, "1"));
        return Stream.of("POST", "PUT", "PATCH", "DELETE")
                .flatMap(method -> headers.stream().map(set -> arguments(method, set)));
    }

    @ParameterizedTest
    @MethodSource("refused")
    void aRefusedRequestChangesNothing(String method, List<String> headers) throws Exception {
        int before = paths.changes();
        HttpRequest.Builder request =
                api.plainRequest(method, TestPaths.CHANGES, "TEST-")
                        .headers(headers.toArray(String[]::new));

        TestApi.assertRefused(ErrorCode.ORIGIN_REFUSED, api.send(request));

        assertEquals(before, paths.changes());
    }

    /** Part 03, section 2: step 2 comes before step 3. */
    @Test
    void theLoginIsCheckedFirst() throws Exception {
        HttpRequest.Builder request = api.plainRequest("POST", TestPaths.CLOSED, "");

        assertEquals(401, api.send(request).statusCode());
    }

    /**
     * No byte of the body is sent, and no end of it. A service that reads it does not answer. It
     * also ends the connection, so it does not read the rest later. The second length is over L20,
     * and it still gives the code of this rule.
     */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "Content-Length: 1000",
                "Content-Length: " + 2 * LIMIT,
                "Transfer-Encoding: chunked"
            })
    void theBodyOfARefusedRequestIsNotRead(String length) throws Exception {
        String head = TestApi.head(BODIES, JSON, length, MARK + ": 1", "Origin: " + FOREIGN);

        String answer = api.answerUntilTheEnd(head);

        assertTrue(answer.startsWith("HTTP/1.1 403 "), answer);
        assertTrue(answer.contains("\"code\":\"origin_refused\""), answer);
    }

    /** Shows that the test above can see a service that reads the body. */
    @Test
    void theBodyOfAPermittedRequestIsRead() throws Exception {
        try (Socket socket = api.open()) {
            socket.setSoTimeout(1_000);
            TestApi.write(
                    socket,
                    TestApi.head(
                            BODIES,
                            JSON,
                            "Content-Length: 2",
                            MARK + ": 1",
                            "Origin: " + TestApi.ORIGIN));
            assertThrows(SocketTimeoutException.class, () -> socket.getInputStream().read());

            socket.setSoTimeout(TestApi.WAIT);
            TestApi.write(socket, "{}");
            assertTrue(firstLine(socket).startsWith("HTTP/1.1 204"));
        }
    }

    /** Else a browser would let another site send our own header. */
    @Test
    void aPreflightOfAnotherOriginIsRefused() throws Exception {
        HttpResponse<String> response =
                api.send(
                        api.plainRequest("OPTIONS", TestPaths.CHANGES, "")
                                .header("Origin", FOREIGN)
                                .header("Access-Control-Request-Method", "POST")
                                .header("Access-Control-Request-Headers", MARK));

        TestApi.assertRefused(ErrorCode.METHOD_NOT_ALLOWED, response);
        assertHasNoCorsHeader(response);
    }

    /** Another origin can send a GET, but its page cannot read the answer. */
    @Test
    void noAnswerHasACorsHeader() throws Exception {
        HttpResponse<String> read =
                api.send(
                        api.plainRequest("GET", "/api/public-config", "")
                                .header("Origin", FOREIGN));

        assertEquals(200, read.statusCode());
        assertHasNoCorsHeader(read);
        assertHasNoCorsHeader(api.send(api.request("POST", TestPaths.CHANGES, "")));
    }

    private static void assertHasNoCorsHeader(HttpResponse<String> response) {
        assertEquals(
                List.of(),
                response.headers().map().keySet().stream()
                        .filter(name -> name.toLowerCase(Locale.ROOT).startsWith("access-control-"))
                        .toList());
    }

    private static String firstLine(Socket socket) throws IOException {
        return new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
                .readLine();
    }
}
