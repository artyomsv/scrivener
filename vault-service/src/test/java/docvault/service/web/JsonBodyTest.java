package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.SSLException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("NFR-68")
class JsonBodyTest {

    private static final String BODIES = "/api/test/bodies";
    private static final int LIMIT = 1024 * 1024;

    private TestApi api;

    @BeforeEach
    void connect() {
        api = new TestApi();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"name\": null}",
                """
                {
                  "name": "TEST-name",
                  "recordId": "00000000-0000-4000-8000-000000000000",
                  "number": 0,
                  "active": false,
                  "kind": "TEST_A",
                  "day": "1970-01-01",
                  "at": "1970-01-01T00:00:00Z",
                  "items": [{"label": "TEST-label"}],
                  "byName": {"TEST-key": "00000000-0000-4000-8000-000000000000"}
                }
                """
            })
    void aGoodBodyIsTaken(String json) throws Exception {
        assertEquals(204, api.post(BODIES, json).statusCode());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                " ",
                "null",
                "[]",
                "\"CANARY-text\"",
                "{\"name\": \"CANARY-value\"",
                "{\"name\": \"CANARY-value\"} {}",
                "{\"CANARY-field\": \"CANARY-value\"}",
                "{\"items\": [{\"CANARY-field\": 0}]}",
                "{\"name\": \"CANARY-1\", \"name\": \"CANARY-2\"}",
                "{\"name\": 0}",
                "{\"name\": true}",
                "{\"name\": {\"CANARY-field\": 0}}",
                "{\"items\": [{\"label\": 0.5}]}",
                "{\"items\": {}}",
                "{\"items\": \"\"}",
                "{\"number\": \"0\"}",
                "{\"number\": \"\"}",
                "{\"number\": \"CANARY-value\"}",
                "{\"number\": 0.5}",
                "{\"number\": true}",
                "{\"active\": 0}",
                "{\"active\": \"true\"}",
                "{\"kind\": 0}",
                "{\"recordId\": 0}",
                "{\"day\": 0}",
                "{\"day\": [1970, 1, 1]}",
                "{\"at\": 0}",
                "{\"byName\": {\"CANARY-key\": \"CANARY-value\"}}"
            })
    void aBodyWithAnotherFormIsMalformed(String json) throws Exception {
        TestApi.assertRefused(ErrorCode.MALFORMED_REQUEST, api.post(BODIES, json));
    }

    @ParameterizedTest
    @CsvSource({
        "recordId, CANARY-value, wrong_format",
        "recordId, '', wrong_format",
        "recordId, AAAAAAAAAAAAAAAAAAAAAA==, wrong_format",
        "day, 1970-02-30, wrong_format",
        "day, 1970-1-1, wrong_format",
        "at, 1970-01-01, wrong_format",
        "kind, CANARY-value, not_allowed",
        "kind, '', not_allowed"
    })
    void aBadValueNamesItsField(String field, String value, String code) throws Exception {
        String fault = "[{\"name\": \"%s\", \"code\": \"%s\"}]".formatted(field, code);

        TestApi.assertRefused(
                ErrorCode.INVALID_FIELD,
                fault,
                api.post(BODIES, "{\"%s\": \"%s\"}".formatted(field, value)));
    }

    /** A record can check itself. Its refusal comes through the JSON reader. */
    @Test
    void aRefusalOfARecordIsKeptAndItsFaultIsOurs() throws Exception {
        TestApi.assertRefused(
                ErrorCode.INVALID_FIELD,
                "[{\"name\": \"label\", \"code\": \"required\"}]",
                api.post("/api/test/checked", "{}"));
        TestApi.assertRefused(
                ErrorCode.INTERNAL_ERROR,
                api.post("/api/test/checked", "{\"label\": \"TEST-fault\"}"));
    }

    @Test
    void theLastPermittedSizeIsTaken() throws Exception {
        String json = "{}" + " ".repeat(LIMIT - 2);

        assertEquals(204, api.post(BODIES, json).statusCode());
    }

    /** No byte of the body is sent. The second length is also over the limit of Quarkus. */
    @ParameterizedTest
    @ValueSource(ints = {LIMIT + 1, 50 * LIMIT})
    void aLongerBodyIsRefusedByItsLength(int length) throws Exception {
        assertTooLarge(answerTo("Content-Length: " + length, ""));
    }

    /** The end of the body never comes. A service that waits for it does not answer. */
    @Test
    void aBodyWithoutALengthIsRefusedAtTheLimit() throws Exception {
        String size = Integer.toHexString(LIMIT + 1);

        assertTooLarge(
                answerTo(
                        "Transfer-Encoding: chunked",
                        size + "\r\n" + " ".repeat(LIMIT + 1) + "\r\n"));
    }

    private static void assertTooLarge(String answer) {
        assertTrue(answer.startsWith("HTTP/1.1 413 "), answer);
        assertTrue(answer.contains("\"code\":\"file_too_large\""), answer);
        assertFalse(answer.contains("CANARY-"), answer);
    }

    /** Reads up to the end of the connection, so the service must close it. */
    private String answerTo(String header, String body) throws IOException {
        try (Socket socket =
                api.client()
                        .sslContext()
                        .getSocketFactory()
                        .createSocket("localhost", TestApi.PORT)) {
            socket.setSoTimeout(20_000);
            String head =
                    "POST %s HTTP/1.1\r\nHost: localhost:%d\r\n".formatted(BODIES, TestApi.PORT)
                            + "Content-Type: application/json\r\n"
                            + header
                            + "\r\n\r\n";
            OutputStream output = socket.getOutputStream();
            output.write((head + body).getBytes(StandardCharsets.UTF_8));
            output.flush();
            ByteArrayOutputStream answer = new ByteArrayOutputStream();
            try {
                socket.getInputStream().transferTo(answer);
            } catch (SocketException | SSLException e) {
                // The service cuts a connection with an unread rest. A time limit is another fault.
            }
            return answer.toString(StandardCharsets.UTF_8);
        }
    }
}
