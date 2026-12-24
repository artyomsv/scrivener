package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.fakeai.FakeAi;
import docvault.fakeai.Script;
import docvault.job.contract.JobLimits;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-GTW-06: each fault of the provider gives its code, and the gateway calls only once. */
@Covers("NFR-07")
class AiProviderFaultsTest {

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "401 | kind: UNAUTHORIZED; text: TEST-CANARY",
                "500 | kind: SERVER_ERROR; text: TEST-CANARY",
                "429 | kind: RATE_LIMITED; text: TEST-CANARY; retryAfterSeconds: 7",
                "200 | kind: BROKEN_BODY; text: {\"choices\": \"TEST-CANARY",
                // The target is on the same server, so a client that follows it is seen there.
                "307 | kind: REDIRECT; location: /TEST-CANARY",
            })
    void aFaultGivesTheStatusOfTheProvider(int status, String script) throws Exception {
        try (FakeAi provider =
                        FakeAi.start(Script.parse(script.replace("; ", "\n")), AiSample.KEY);
                TestGateway gateway =
                        TestGateway.withProvider(
                                provider.uri(), provider.clientContext(), JobLimits.AI_TIMEOUT)) {
            String answer = gateway.ask(AiSample.all());

            assertProviderError(status, answer);
            assertEquals(status == 429, answer.contains("\r\nRetry-after: 7\r\n"), answer);
            assertEquals(1, provider.requests().size());
        }
    }

    /** The other rows of the table in part 04, section 19.4. A number helps only if it is known. */
    @ParameterizedTest
    @CsvSource({
        "400, 7, false",
        "403, 7, false",
        "404, 7, false",
        "413, 7, false",
        "422, 7, false",
        "201, 7, false",
        "204, 7, false",
        "302, 7, false",
        "418, 7, false",
        "429, 'Thu, 01 Jan 1970 00:00:00 GMT', false",
        "503, CANARY, false",
        "503, 7, true",
        "529, 7, true",
    })
    void eachOtherStatusHasItsAnswer(int status, String retryAfter, boolean passed)
            throws Exception {
        TestUnit certificate = TestUnit.service();
        try (FakeService provider = new FakeService(certificate);
                TestGateway gateway = TestGateway.withProvider(provider, certificate)) {
            provider.answerWith(exchange -> {
                exchange.getResponseHeaders().set("Retry-After", retryAfter);
                exchange.getResponseHeaders().set("Location", "/CANARY");
                byte[] body = "{\"code\":\"CANARY\"}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, status == 204 ? -1 : body.length);
                if (status != 204) {
                    exchange.getResponseBody().write(body);
                }
            });

            String answer = gateway.ask(AiSample.all());

            assertProviderError(status, answer);
            assertEquals(passed, answer.contains("\r\nRetry-after: 7\r\n"), answer);
            assertEquals(passed, answer.contains("\r\nRetry-after:"), answer);
            assertEquals(1, provider.calls().size());
        }
    }

    @Test
    void anAnswerOverTheLimitIsRefused() throws Exception {
        TestUnit certificate = TestUnit.service();
        try (FakeService provider = new FakeService(certificate);
                TestGateway gateway = TestGateway.withProvider(provider, certificate)) {
            for (int more : List.of(0, 1)) {
                String spaces = " ".repeat(2 * 1024 * 1024 - AiSample.ANSWER.length() + more);
                byte[] body = (AiSample.ANSWER + spaces).getBytes(StandardCharsets.UTF_8);
                provider.answerWith(exchange -> {
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                });

                String answer = gateway.ask(AiSample.all());

                if (more == 0) {
                    assertTrue(answer.startsWith("HTTP/1.1 200 "), answer);
                } else {
                    assertProviderError(200, answer);
                }
            }
        }
    }

    /** The first one never answers, the second one never ends. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aLateAnswerGivesATimeout(boolean starts) throws Exception {
        TestUnit certificate = TestUnit.service();
        try (FakeService provider = new FakeService(certificate);
                TestGateway gateway =
                        TestGateway.withProvider(
                                provider.origin(),
                                certificate.sandboxTls(),
                                Duration.ofMillis(500))) {
            provider.answerWith(exchange -> {
                if (starts) {
                    exchange.sendResponseHeaders(200, 100);
                    exchange.getResponseBody().write('{');
                    exchange.getResponseBody().flush();
                }
                sleep(Duration.ofMinutes(1));
            });

            assertTimeout(gateway.ask(AiSample.all()));
            assertEquals(1, provider.calls().size());
        }
    }

    @Test
    void theFakeProviderCanBeLateToo() throws Exception {
        String script =
                "kind: LATE\ntext: TEST-\ninputTokens: 7\noutputTokens: 3\ndelayMillis: 60000";
        try (FakeAi provider = FakeAi.start(Script.parse(script), AiSample.KEY);
                TestGateway gateway =
                        TestGateway.withProvider(
                                provider.uri(), provider.clientContext(), Duration.ofMillis(500))) {
            assertTimeout(gateway.ask(AiSample.all()));
            assertEquals(1, provider.requests().size());
        }
    }

    @Test
    void anotherCertificateIsRefused() throws Exception {
        try (FakeAi provider =
                FakeAi.start(Script.parse("kind: NO_USAGE\ntext: TEST-"), AiSample.KEY)) {
            assertNoProvider(provider.uri(), TestUnit.service().sandboxTls());
            // The CAs of the Java runtime do not know it either.
            assertNoProvider(provider.uri(), SSLContext.getDefault());

            assertEquals(List.of(), provider.requests());
        }
    }

    /** The certificate is trusted, but it belongs to another host. */
    @Test
    void anotherNameIsRefused() throws Exception {
        TestUnit other = TestUnit.create("other.localhost");
        try (FakeService provider = new FakeService(other)) {
            assertNoProvider(provider.origin(), other.sandboxTls());

            assertEquals(List.of(), provider.calls());
        }
    }

    @Test
    void aProviderThatIsAwayHasNoStatus() throws Exception {
        TestUnit certificate = TestUnit.service();
        URI address;
        try (FakeService provider = new FakeService(certificate)) {
            address = provider.origin();
        }
        assertNoProvider(address, certificate.sandboxTls());
    }

    /**
     * The JDK server ends a slow answer itself. It must wait longer than we wait for the provider.
     */
    @Test
    void theServerWaitsLongerThanTheProviderMayTake() {
        long server = Long.parseLong(ServerLimits.PRODUCTION.get("sun.net.httpserver.maxRspTime"));

        assertTrue(server >= JobLimits.AI_TIMEOUT.plusSeconds(30).toSeconds());
        assertTrue(Limits.PRODUCTION.callTime().compareTo(Duration.ofSeconds(server)) > 0);
    }

    private static void assertNoProvider(URI address, SSLContext trust) throws Exception {
        try (TestGateway gateway = TestGateway.withProvider(address, trust, JobLimits.AI_TIMEOUT)) {
            String answer = gateway.ask(AiSample.all());

            assertTrue(answer.startsWith("HTTP/1.1 502 "), answer);
            assertTrue(answer.endsWith("\"status\":502,\"code\":\"ai_provider_error\"}"), answer);
        }
    }

    private static void assertProviderError(int status, String answer) {
        assertTrue(answer.startsWith("HTTP/1.1 502 "), answer);
        assertTrue(
                answer.endsWith(
                        "{\"type\":\"about:blank\",\"status\":502,\"code\":\"ai_provider_error\","
                                + "\"providerStatus\":"
                                + status
                                + "}"),
                answer);
        assertFalse(answer.contains("CANARY"), answer);
    }

    private static void assertTimeout(String answer) {
        assertTrue(answer.startsWith("HTTP/1.1 504 "), answer);
        assertTrue(answer.endsWith("\"status\":504,\"code\":\"ai_provider_timeout\"}"), answer);
    }

    private static void sleep(Duration time) {
        try {
            Thread.sleep(time);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
