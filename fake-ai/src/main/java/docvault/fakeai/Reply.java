package docvault.fakeai;

import java.util.Map;

/** Status, own headers and body of one answer in the form of chat completions. */
record Reply(int status, Map<String, String> headers, String body) {

    static Reply of(ScriptedAnswer answer, String key) {
        return switch (answer.kind()) {
            case TEXT, LATE -> ok(completion(text(answer, ""), "stop", usage(answer)));
            case CUT -> ok(completion(text(answer, ""), "length", usage(answer)));
            case REPEATS_KEY -> ok(completion(text(answer, " " + key), "stop", usage(answer)));
            case NO_USAGE -> ok(completion(text(answer, ""), "stop", ""));
            case TOOL_CALL -> ok(completion(toolCall(answer), "tool_calls", usage(answer)));
            case BROKEN_BODY -> ok(answer.field(ScriptedAnswer.TEXT));
            case UNAUTHORIZED -> error(401, answer.field(ScriptedAnswer.TEXT));
            case SERVER_ERROR -> error(500, answer.field(ScriptedAnswer.TEXT));
            case RATE_LIMITED ->
                    new Reply(
                            429,
                            Map.of("Retry-After", answer.field(ScriptedAnswer.RETRY_AFTER)),
                            errorBody(answer.field(ScriptedAnswer.TEXT)));
            case REDIRECT ->
                    new Reply(307, Map.of("Location", answer.field(ScriptedAnswer.LOCATION)), "");
        };
    }

    static Reply error(int status, String message) {
        return new Reply(status, Map.of(), errorBody(message));
    }

    private static Reply ok(String body) {
        return new Reply(200, Map.of(), body);
    }

    private static String errorBody(String message) {
        return "{\"error\":{\"message\":" + quoted(message) + ",\"type\":\"TEST-error\"}}";
    }

    private static String completion(String message, String finishReason, String usage) {
        return "{\"id\":\"TEST-completion\",\"object\":\"chat.completion\",\"created\":0,"
                + "\"model\":\"TEST-model\",\"choices\":[{\"index\":0,\"message\":"
                + message
                + ",\"finish_reason\":"
                + quoted(finishReason)
                + "}]"
                + usage
                + "}";
    }

    private static String text(ScriptedAnswer answer, String end) {
        return "{\"role\":\"assistant\",\"content\":"
                + quoted(answer.field(ScriptedAnswer.TEXT) + end)
                + "}";
    }

    private static String toolCall(ScriptedAnswer answer) {
        return "{\"role\":\"assistant\",\"content\":null,\"tool_calls\":[{\"id\":\"TEST-call\","
                + "\"type\":\"function\",\"function\":{\"name\":"
                + quoted(answer.field(ScriptedAnswer.TOOL))
                + ",\"arguments\":"
                + quoted(answer.field(ScriptedAnswer.ARGUMENTS))
                + "}}]}";
    }

    private static String usage(ScriptedAnswer answer) {
        long input = answer.inputTokens();
        long output = answer.outputTokens();
        return ",\"usage\":{\"prompt_tokens\":"
                + input
                + ",\"completion_tokens\":"
                + output
                + ",\"total_tokens\":"
                + (input + output)
                + "}";
    }

    /** A JSON text. A field of the script is one line, so only a tab can be a control character. */
    private static String quoted(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\t", "\\t") + "\"";
    }
}
