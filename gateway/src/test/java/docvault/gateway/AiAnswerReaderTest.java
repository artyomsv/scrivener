package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.gateway.AiAnswer.Use;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** T-GTW-02: only the known fields of part 04, section 19.4 come out of an answer. */
@Covers("NFR-27")
class AiAnswerReaderTest {

    private static final String TEXT = "\"role\": \"assistant\", \"content\": \"TEST-answer\"";

    @Test
    void allOtherFieldsAreLeftOut() throws Exception {
        String answer =
                """
                {"id": "CANARY-id", "object": "CANARY", "created": 0, "model": "CANARY-model",
                  "service_tier": null, "CANARY": [{"CANARY": {}}],
                  "choices": [
                    {"index": 5, "logprobs": {"CANARY": []}, "finish_reason": "tool_calls",
                      "message": {"role": "assistant", "content": "TEST-answer", "refusal": null,
                        "reasoning_content": "CANARY", "annotations": [], "tool_calls": [
                          {"index": 0, "id": "TEST-1", "type": "function", "CANARY": 0,
                            "function": {"name": "TEST_tool", "arguments": "{", "CANARY": 0}}]}},
                    {"CANARY": 0}],
                  "usage": {"prompt_tokens": 7, "completion_tokens": 3, "total_tokens": 10,
                    "prompt_tokens_details": {"CANARY": 0}}}
                """;

        String expected =
                """
                {"id":"9","choices":[{"index":0,"message":{"role":"assistant",
                "content":"TEST-answer","tool_calls":[{"id":"TEST-1","type":"function",
                "function":{"name":"TEST_tool","arguments":"{"}}]},
                "finish_reason":"tool_calls"}],
                "usage":{"prompt_tokens":7,"completion_tokens":3}}
                """;
        assertEquals(expected.replace("\n", ""), written(answer, 9));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"role\": \"assistant\"",
                "\"role\": \"assistant\", \"content\": null",
                "\"role\": \"assistant\", \"content\": null, \"tool_calls\": null",
                "\"role\": \"assistant\", \"content\": null, \"tool_calls\": []",
            })
    void anAnswerWithoutTextIsReadable(String message) throws Exception {
        assertEquals(
                "{\"id\":\"1\",\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\","
                        + "\"content\":null},\"finish_reason\":null}]}",
                written(withMessage(message, ""), 1));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "TEST-",
                "[]",
                "{}",
                "{\"choices\": []}",
                "{\"choices\": [{}]}",
                "{\"choices\": [null]}",
                "{\"choices\": {}}",
                "{\"choices\": [{\"message\": {\"content\": \"TEST-\"}}]}",
                "{\"choices\": [{\"message\": {\"role\": \"user\", \"content\": \"TEST-\"}}]}",
            })
    void anAnswerWithoutAMessageIsBroken(String answer) {
        assertEquals(Optional.empty(), read(answer));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"content\": 0",
                "\"content\": [{\"type\": \"text\", \"text\": \"TEST-\"}]",
                "\"content\": \"\\ud83d\"",
                "\"content\": \"a\", \"content\": \"a\"",
                "\"tool_calls\": {}",
                "\"tool_calls\": [{}]",
                "\"tool_calls\": [{\"id\": \"a\", \"type\": \"custom\","
                        + " \"function\": {\"name\": \"a\", \"arguments\": \"\"}}]",
                "\"tool_calls\": [{\"id\": \"a\", \"function\": {\"name\": \"a\"}}]",
                "\"tool_calls\": [{\"id\": \"a\","
                        + " \"function\": {\"name\": \"a\", \"arguments\": {}}}]",
            })
    void aFieldInAnotherFormBreaksTheAnswer(String field) {
        assertEquals(Optional.empty(), read(withMessage("\"role\": \"assistant\", " + field, "")));
    }

    @Test
    void halfAnAnswerIsBroken() {
        String good = withMessage(TEXT, "");

        assertEquals(Optional.empty(), read(good.substring(0, good.length() - 1)));
        assertEquals(Optional.empty(), read(good + "{}"));
        assertEquals(
                Optional.empty(),
                read(good.replace("\"message\"", "\"finish_reason\": \"A b\", \"message\"")));
    }

    /** The text is good, so the answer is good. Its numbers count as missing. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "null",
                "[]",
                "{}",
                "{\"prompt_tokens\": 7}",
                "{\"prompt_tokens\": 7, \"completion_tokens\": null}",
                "{\"prompt_tokens\": 7, \"completion_tokens\": -1}",
                "{\"prompt_tokens\": 7, \"completion_tokens\": 3.0}",
                "{\"prompt_tokens\": 7, \"completion_tokens\": \"3\"}",
                "{\"prompt_tokens\": 7, \"completion_tokens\": 9223372036854775808}",
            })
    void wrongNumbersCountAsMissing(String usage) {
        AiAnswer answer = read(withMessage(TEXT, ", \"usage\": " + usage)).orElseThrow();

        assertEquals(Optional.empty(), answer.use());
        assertEquals(Optional.of("TEST-answer"), answer.text());
    }

    @Test
    void theLargestNumbersFit() {
        String usage =
                ", \"usage\": {\"prompt_tokens\": 9223372036854775807, \"completion_tokens\": 0}";

        assertEquals(
                Optional.of(new Use(Long.MAX_VALUE, 0)),
                read(withMessage(TEXT, usage)).orElseThrow().use());
    }

    @Test
    void noTextShowsTheContent() {
        AiAnswer answer =
                read(withMessage(
                                "\"role\": \"assistant\", \"content\": \"CANARY\", \"tool_calls\":"
                                        + " [{\"id\": \"CANARY\", \"function\": {\"name\":"
                                        + " \"CANARY\", \"arguments\": \"CANARY\"}}]",
                                ""))
                        .orElseThrow();

        String shown = answer + answer.toolCalls().toString();
        assertFalse(shown.contains("CANARY"), shown);
    }

    private static String withMessage(String message, String more) {
        return "{\"choices\": [{\"message\": {" + message + "}}]" + more + "}";
    }

    private static Optional<AiAnswer> read(String answer) {
        return AiAnswerReader.read(answer.getBytes(StandardCharsets.UTF_8), AiSample.KEY);
    }

    private static String written(String answer, long number) throws Exception {
        return new String(read(answer).orElseThrow().json(number), StandardCharsets.UTF_8);
    }
}
