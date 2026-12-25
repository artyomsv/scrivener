package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.fakeai.FakeAi;
import docvault.fakeai.Script;
import docvault.gateway.AiRefusedException.Reason;
import docvault.job.contract.ToolSet;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** AI requests, and the field table of docs/spec/04, section 19.3, as a list per kind of object. */
final class AiSample {

    static final AiJob AGENT = new AiJob("TEST-model", ToolSet.AGENT, 4096);
    static final AiJob READING = new AiJob("TEST-model", ToolSet.NONE, 4096);

    /** The AI key of the tests. It starts as fake-ai wants it. */
    static final String KEY = "TEST-CANARY-ai-key";

    /** A good answer of a provider. */
    static final String ANSWER =
            "{\"choices\": [{\"message\": {\"role\": \"assistant\","
                    + " \"content\": \"TEST-answer\"}, \"finish_reason\": \"stop\"}]}";

    /** A valid base64 text of 3 bytes. The gateway does not look into an image. */
    static final String IMAGE = "data:image/png;base64,VEVT";

    /** The permitted fields of each kind of object. Each name is a mark in {@link #ALL}. */
    static final Map<String, Set<String>> SCHEMA =
            Map.ofEntries(
                    Map.entry(
                            "request",
                            Set.of(
                                    "model",
                                    "messages",
                                    "max_tokens",
                                    "max_completion_tokens",
                                    "temperature",
                                    "response_format",
                                    "tools",
                                    "tool_choice",
                                    "parallel_tool_calls",
                                    "n",
                                    "stream")),
                    Map.entry("user", Set.of("role", "content")),
                    Map.entry("assistant", Set.of("role", "content", "tool_calls")),
                    Map.entry("tool-answer", Set.of("role", "content", "tool_call_id")),
                    Map.entry("text-part", Set.of("type", "text")),
                    Map.entry("image-part", Set.of("type", "image_url")),
                    Map.entry("image", Set.of("url", "detail")),
                    Map.entry("call", Set.of("id", "type", "function")),
                    Map.entry("called", Set.of("name", "arguments")),
                    Map.entry("format", Set.of("type", "json_schema")),
                    Map.entry("schema", Set.of("name", "strict", "schema")),
                    Map.entry("tool", Set.of("type", "function")),
                    Map.entry("definition", Set.of("name", "description", "parameters", "strict")),
                    Map.entry("choice", Set.of("type", "function")),
                    Map.entry("chosen", Set.of("name")));

    /** Fields of the providers that the gateway does not know (their pages, 24.12.2026). */
    private static final Set<String> OF_PROVIDERS =
            Set.of(
                    "audio",
                    "container",
                    "conversation",
                    "custom",
                    "file",
                    "file_id",
                    "frequency_penalty",
                    "function_call",
                    "functions",
                    "input_audio",
                    "logit_bias",
                    "logprobs",
                    "mcp_servers",
                    "metadata",
                    "modalities",
                    "moderation",
                    "prediction",
                    "presence_penalty",
                    "previous_response_id",
                    "prompt_cache_breakpoint",
                    "prompt_cache_key",
                    "prompt_cache_options",
                    "prompt_cache_retention",
                    "reasoning_effort",
                    "refusal",
                    "safety_identifier",
                    "seed",
                    "service_tier",
                    "stop",
                    "store",
                    "stream_options",
                    "thinking",
                    "top_logprobs",
                    "top_p",
                    "user",
                    "verbosity",
                    "web_search_options");

    /** One request with each kind of object. Only the second name of the output cap is missing. */
    private static final String ALL =
            """
            {<request>
              "model": "TEST-model",
              "messages": [
                {"role": "system", "content": "TEST-rules"},
                {<user>"role": "user", "content": [
                  {<text-part>"type": "text", "text": "TEST-question"},
                  {<image-part>"type": "image_url", "image_url": {<image>
                    "url": "data:image/png;base64,VEVT", "detail": "low"}}]},
                {<assistant>"role": "assistant", "content": "TEST-thought", "tool_calls": [
                  {<call>"id": "TEST-1", "type": "function", "function": {<called>
                    "name": "calculate", "arguments": "{}"}}]},
                {<tool-answer>"role": "tool", "tool_call_id": "TEST-1", "content": "CHF 0.01"}],
              "max_tokens": 4096,
              "temperature": 0,
              "response_format": {<format>"type": "json_schema", "json_schema": {<schema>
                "name": "TEST-answer", "strict": true,
                "schema": {"$defs": {"a": {"type": "null"}}, "$ref": "#/$defs/a"}}},
              "tools": [{<tool>"type": "function", "function": {<definition>
                "name": "calculate", "description": "CANARY-text", "strict": true,
                "parameters": {"CANARY-field": 0}}}],
              "tool_choice": {<choice>"type": "function", "function": {<chosen>
                "name": "calculate"}},
              "parallel_tool_calls": false,
              "n": 1,
              "stream": false
            }
            """;

    private AiSample() {}

    static String all() {
        return ALL.replaceAll("<[a-z-]+>", "");
    }

    /** The same request with one more field in this kind of object. */
    static String with(String kind, String field) {
        String mark = "<" + kind + ">";
        if (!ALL.contains(mark)) {
            throw new IllegalArgumentException("No object " + kind);
        }
        return ALL.replace(mark, field + ", ").replaceAll("<[a-z-]+>", "");
    }

    /** All names of the other objects, of the providers, and one of nobody. */
    static List<String> unknownFields(String kind) {
        Set<String> names =
                Stream.concat(
                                SCHEMA.values().stream().flatMap(Set::stream),
                                Stream.concat(
                                        OF_PROVIDERS.stream(),
                                        Stream.of("TEST_field", "Model", "model ", "")))
                        .collect(Collectors.toCollection(TreeSet::new));
        names.removeAll(SCHEMA.get(kind));
        return List.copyOf(names);
    }

    /** A fake provider with this script, as docvault.fakeai.Script describes it. */
    static FakeAi provider(String script) throws Exception {
        TestGateway.setServerLimits();
        return FakeAi.start(Script.parse(script), KEY);
    }

    /** A small request with these further fields. */
    static String request(String fields) {
        return requestWith("{\"role\": \"user\", \"content\": \"TEST-question\"}", fields);
    }

    static String requestWith(String messages, String fields) {
        return "{\"model\": \"TEST-model\", \"messages\": [%s], %s}".formatted(messages, fields);
    }

    static String messages(String messages) {
        return requestWith(messages, "\"max_tokens\": 1");
    }

    static String image(String url) {
        return messages(
                "{\"role\": \"user\", \"content\": [{\"type\": \"image_url\","
                        + " \"image_url\": {\"url\": \""
                        + url
                        + "\"}}]}");
    }

    static AiRequest read(String request) throws AiRefusedException {
        return read(request, AGENT);
    }

    static AiRequest read(String request, AiJob job) throws AiRefusedException {
        return AiRequestReader.read(
                new ByteArrayInputStream(request.getBytes(StandardCharsets.UTF_8)), job);
    }

    static void assertRefused(String request) {
        assertThrows(AiRefusedException.class, () -> read(request), request);
    }

    static void assertRefused(Reason reason, String request) {
        AiRefusedException refused =
                assertThrows(AiRefusedException.class, () -> read(request), request);
        assertEquals(reason, refused.reason(), request);
    }
}
