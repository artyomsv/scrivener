package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.fakeai.FakeAi;
import docvault.fakeai.Script;
import docvault.fakeai.SeenRequest;
import docvault.job.contract.JobLimits;
import docvault.job.contract.ToolSet;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** T-GTW-02: what arrives at the provider, and the new answer for the sandbox. */
@Covers("NFR-27")
class AiCallTest {

    private static final String SCRIPT =
            """
            kind: TEXT
            text: TEST-answer
            inputTokens: 7
            outputTokens: 3

            kind: TOOL_CALL
            tool: TEST_tool
            arguments: {"a":"TEST-"}
            inputTokens: 7
            outputTokens: 3

            kind: CUT
            text: TEST-cut
            inputTokens: 7
            outputTokens: 3

            kind: NO_USAGE
            text: TEST-answer
            """;

    private static final String USAGE = ",\"usage\":{\"prompt_tokens\":7,\"completion_tokens\":3}}";

    private FakeAi provider;
    private TestGateway gateway;

    @BeforeEach
    void start() throws Exception {
        provider = FakeAi.start(Script.parse(SCRIPT), AiSample.KEY);
        gateway =
                TestGateway.withProvider(
                        provider.uri(), provider.clientContext(), JobLimits.AI_TIMEOUT);
    }

    @AfterEach
    void stop() {
        gateway.close();
        provider.close();
    }

    @Test
    void theNewRequestHoldsOnlyTheKnownFields() throws Exception {
        gateway.ask(AiSample.all());

        String expected =
                """
                {"model":"TEST-model","messages":[
                {"role":"system","content":"TEST-rules"},
                {"role":"user","content":[{"type":"text","text":"TEST-question"},
                {"type":"image_url","image_url":
                {"url":"data:image/png;base64,VEVT","detail":"low"}}]},
                {"role":"assistant","content":"TEST-thought","tool_calls":[
                {"id":"TEST-1","type":"function","function":
                {"name":"calculate","arguments":"{}"}}]},
                {"role":"tool","content":"CHF 0.01","tool_call_id":"TEST-1"}],
                "max_tokens":4096,"temperature":0.0,
                "response_format":{"type":"json_schema","json_schema":
                {"name":"TEST-answer","strict":true,"schema":
                {"$defs":{"a":{"type":"null"}},"$ref":"#/$defs/a"}}},
                "tools":[TOOL],
                "tool_choice":{"type":"function","function":{"name":"calculate"}},
                "parallel_tool_calls":false,"stream":false}
                """;
        String body = onlyRequest().body();
        assertEquals(
                expected.replace("\n", ""),
                body.replaceFirst("(?<=\"tools\":\\[).*(?=],\"tool_choice\")", "TOOL"));
    }

    @Test
    void aSmallRequestGetsOnlyTheFieldForTheWholeAnswer() throws Exception {
        gateway.ask(AiSample.request("\"max_completion_tokens\": 1, \"n\": 1"));

        assertEquals(
                "{\"model\":\"TEST-model\",\"messages\":"
                        + "[{\"role\":\"user\",\"content\":\"TEST-question\"}],"
                        + "\"max_completion_tokens\":1,\"stream\":false}",
                onlyRequest().body());
    }

    /** The sandbox sent the name "calculate" with a description and parameters of its own. */
    @Test
    void theProviderGetsOurOwnToolDefinition() throws Exception {
        assertTrue(AiSample.all().contains("\"description\": \"CANARY-text\""));

        gateway.ask(AiSample.all());

        String body = onlyRequest().body().replaceAll("\\s", "");
        String ours = toolFile();
        String calculate =
                ours.substring(
                        ours.indexOf("{\"name\":\"calculate\""),
                        ours.indexOf(",{\"name\":\"propose\""));
        assertTrue(calculate.contains("\"PERCENT_OF\""), calculate);
        assertTrue(
                body.contains("\"tools\":[{\"type\":\"function\",\"function\":" + calculate + "}]"),
                body);
        assertFalse(body.contains("CANARY"), body);
    }

    private static String toolFile() throws IOException {
        try (InputStream file = ToolSet.class.getResourceAsStream("/contract/v1/tools.json")) {
            return new String(file.readAllBytes(), StandardCharsets.UTF_8).replaceAll("\\s", "");
        }
    }

    @Test
    void onlyOurHeadersArrive() throws Exception {
        gateway.ask(
                AiSample.all(),
                "Authorization: Bearer CANARY-token",
                "Accept: text/CANARY",
                "Accept-Encoding: gzip",
                "User-Agent: CANARY-agent",
                "Cookie: CANARY=a",
                "X-Docvault-End: ok",
                "X-CANARY: a");

        SeenRequest request = onlyRequest();
        assertEquals(FakeAi.PATH, request.target());
        Map<String, List<String>> headers = new HashMap<>(request.headers());
        // The HTTP client adds these three.
        assertEquals(List.of(provider.uri().getAuthority()), headers.remove("host"));
        assertTrue(headers.remove("user-agent").getFirst().startsWith("Java-http-client/"));
        assertEquals(
                List.of(String.valueOf(request.body().length())), headers.remove("content-length"));
        assertEquals(
                Map.of(
                        "authorization", List.of("Bearer " + AiSample.KEY),
                        "content-type", List.of("application/json"),
                        "accept", List.of("application/json"),
                        "accept-encoding", List.of("identity")),
                headers);
    }

    @ParameterizedTest
    @ValueSource(strings = {"?a=CANARY", "?", "/CANARY", "#CANARY"})
    void anotherAddressReachesNobody(String more) throws Exception {
        String answer = gateway.askAt("/ai/v1/chat/completions" + more, AiSample.all());

        assertTrue(answer.contains("\"code\":\"route_refused\""), answer);
        assertEquals(List.of(), provider.requests());
    }

    /** The number instead of the ID counts the answers. */
    @Test
    void theAnswerIsWrittenNew() throws Exception {
        List<String> expected =
                List.of(
                        answer(1, "\"content\":\"TEST-answer\"", "stop") + USAGE,
                        answer(
                                        2,
                                        "\"content\":null,\"tool_calls\":[{\"id\":\"TEST-call\","
                                                + "\"type\":\"function\",\"function\":"
                                                + "{\"name\":\"TEST_tool\",\"arguments\":"
                                                + "\"{\\\"a\\\":\\\"TEST-\\\"}\"}}]",
                                        "tool_calls")
                                + USAGE,
                        answer(3, "\"content\":\"TEST-cut\"", "length") + USAGE,
                        answer(4, "\"content\":\"TEST-answer\"", "stop") + "}");
        for (String body : expected) {
            String answer = gateway.ask(AiSample.all());

            assertTrue(answer.startsWith("HTTP/1.1 200 "), answer);
            assertTrue(answer.contains("\r\nContent-type: application/json\r\n"), answer);
            assertTrue(answer.endsWith("\r\n\r\n" + body), answer);
        }
        assertTrue(gateway.lines(1).getFirst().startsWith("gw route=ai status=200 ms="));
    }

    private static String answer(int number, String message, String finishReason) {
        return "{\"id\":\""
                + number
                + "\",\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\","
                + message
                + "},\"finish_reason\":\""
                + finishReason
                + "\"}]";
    }

    private SeenRequest onlyRequest() {
        assertEquals(1, provider.requests().size());
        return provider.requests().getFirst();
    }
}
