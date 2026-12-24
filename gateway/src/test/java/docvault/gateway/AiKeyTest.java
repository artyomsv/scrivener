package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.fakeai.FakeAi;
import docvault.fakeai.Script;
import docvault.job.contract.JobLimits;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-GTW-03: a provider that sends the AI key back. The gateway has no metric that could hold it.
 */
@Covers("NFR-23")
class AiKeyTest {

    private static final String KEY = AiSample.KEY;
    private static final String TOKENS = "\ninputTokens: 7\noutputTokens: 3\n";

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "200 | kind: REPEATS_KEY; text: TEST-answer",
                "200 | kind: TOOL_CALL; tool: calculate; arguments: {~a~:~@~}",
                "200 | kind: TOOL_CALL; tool: @; arguments: {~a~:~TEST-~}",
            })
    void aGoodAnswerHoldsAMask(int status, String script) throws Exception {
        String answer = ask(status, script(script) + TOKENS);

        assertTrue(answer.contains(AiAnswerReader.MASK), answer);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "502 | kind: UNAUTHORIZED; text: @",
                "502 | kind: SERVER_ERROR; text: @",
                "502 | kind: RATE_LIMITED; text: @; retryAfterSeconds: 7",
                "502 | kind: BROKEN_BODY; text: @",
                "502 | kind: REDIRECT; location: /@",
            })
    void anErrorHoldsNothingOfTheProvider(int status, String script) throws Exception {
        String answer = ask(status, script(script));

        assertFalse(answer.contains("TEST"), answer);
    }

    /** "@" stands for the key, and "~" for a quotation mark, which means something in this list. */
    private static String script(String line) {
        return line.replace("; ", "\n").replace('~', '"').replace("@", KEY);
    }

    private static String ask(int status, String script) throws Exception {
        try (FakeAi provider = FakeAi.start(Script.parse(script), KEY);
                TestGateway gateway =
                        TestGateway.withProvider(
                                provider.uri(), provider.clientContext(), JobLimits.AI_TIMEOUT)) {
            String answer = gateway.ask(AiSample.all());
            assertTrue(answer.startsWith("HTTP/1.1 " + status + " "), answer);
            // The control: the provider had the key.
            assertEquals(
                    List.of("Bearer " + KEY),
                    provider.requests().getFirst().headers().get("authorization"));
            assertFalse(answer.contains(KEY), answer);
            assertFalse(gateway.lines(1).toString().contains(KEY));
            return answer;
        }
    }

    @Test
    void aHeaderOfTheProviderNeverComesBack() throws Exception {
        TestUnit certificate = TestUnit.service();
        try (FakeService provider = new FakeService(certificate);
                TestGateway gateway = TestGateway.withProvider(provider, certificate)) {
            for (int status : List.of(200, 429)) {
                provider.answerWith(exchange -> {
                    for (String name : List.of("X-Test", "Retry-After", "Content-Type")) {
                        exchange.getResponseHeaders().set(name, KEY);
                    }
                    byte[] body = AiSample.ANSWER.getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(status, body.length);
                    exchange.getResponseBody().write(body);
                });

                String answer = gateway.ask(AiSample.all());

                assertFalse(answer.contains(KEY), answer);
                assertFalse(answer.contains("\r\nX-test:"), answer);
            }
            assertEquals(2, provider.calls().size());
        }
    }

    /** An escape in the JSON text of the provider is another spelling of the same key. */
    @ParameterizedTest
    @ValueSource(strings = {"\\u0054EST", "T\\u0045ST"})
    void anEscapedKeyIsMaskedToo(String start) {
        String escaped = KEY.replaceFirst("TEST", start.replace("\\", "\\\\"));
        String body = AiSample.ANSWER.replace("TEST-answer", "a " + escaped + " b " + KEY);

        AiAnswer answer =
                AiAnswerReader.read(body.getBytes(StandardCharsets.UTF_8), KEY).orElseThrow();

        assertEquals("a *** b ***", answer.text().orElseThrow());
    }
}
