package docvault.gateway;

import java.util.List;
import java.util.Optional;
import java.util.Set;

// holds content
/**
 * All that the gateway takes over from an AI request of the sandbox (docs/spec/04, section 19.3).
 * The model is not here, because it is always the one of the job.
 *
 * @param outputField the provider gets the same field name
 * @param tools only names. The gateway has its own definitions
 * @param oneToolCall the request had "parallel_tool_calls": false
 */
record AiRequest(
        List<AiMessage> messages,
        OutputField outputField,
        int maxOutputTokens,
        Optional<Double> temperature,
        Optional<AnswerFormat> answerFormat,
        Set<AiTool> tools,
        Optional<ToolChoice> toolChoice,
        boolean oneToolCall) {

    enum OutputField {
        MAX_TOKENS,
        MAX_COMPLETION_TOKENS
    }

    enum FormatType {
        TEXT,
        JSON_OBJECT,
        JSON_SCHEMA
    }

    // holds content
    record AnswerFormat(FormatType type, Optional<Schema> schema) {

        @Override
        public String toString() {
            return "AnswerFormat[]";
        }
    }

    // holds content
    record Schema(String name, boolean strict, String json) {

        @Override
        public String toString() {
            return "Schema[" + json.length() + "]";
        }
    }

    /** A rule, or the one tool that the model must call. */
    sealed interface ToolChoice permits ToolRule, AiTool {}

    enum ToolRule implements ToolChoice {
        AUTO,
        NONE,
        REQUIRED
    }

    @Override
    public String toString() {
        return "AiRequest[" + messages.size() + "]";
    }
}
