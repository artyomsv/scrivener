package docvault.gateway;

import com.fasterxml.jackson.core.JsonGenerator;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Optional;

// holds content
/**
 * All that the gateway takes over from a good answer of the provider (docs/spec/04, section 19.4).
 * The key is already masked in each text.
 */
record AiAnswer(
        Optional<String> text,
        List<Called> toolCalls,
        Optional<String> finishReason,
        Optional<Use> use) {

    // holds content
    /** The model can invent a tool, so the name is a text here. The agent refuses it. */
    record Called(String id, String name, String arguments) {

        @Override
        public String toString() {
            return "Called[" + arguments.length() + "]";
        }
    }

    record Use(long inputTokens, long outputTokens) {}

    /** The new answer for the sandbox. The number stands for the ID of the provider. */
    byte[] json(long number) throws IOException {
        ByteArrayOutputStream json = new ByteArrayOutputStream();
        try (JsonGenerator out = StrictJson.writer(json)) {
            out.writeStartObject();
            out.writeStringField("id", String.valueOf(number));
            out.writeArrayFieldStart("choices");
            out.writeStartObject();
            out.writeNumberField("index", 0);
            writeMessage(out);
            out.writeFieldName("finish_reason");
            writeTextOrNull(out, finishReason);
            out.writeEndObject();
            out.writeEndArray();
            if (use.isPresent()) {
                out.writeObjectFieldStart("usage");
                out.writeNumberField("prompt_tokens", use.get().inputTokens());
                out.writeNumberField("completion_tokens", use.get().outputTokens());
                out.writeEndObject();
            }
            out.writeEndObject();
        }
        return json.toByteArray();
    }

    private void writeMessage(JsonGenerator out) throws IOException {
        out.writeObjectFieldStart("message");
        out.writeStringField("role", "assistant");
        out.writeFieldName("content");
        writeTextOrNull(out, text);
        if (!toolCalls.isEmpty()) {
            out.writeArrayFieldStart("tool_calls");
            for (Called call : toolCalls) {
                out.writeStartObject();
                out.writeStringField("id", call.id());
                out.writeStringField("type", "function");
                out.writeObjectFieldStart("function");
                out.writeStringField("name", call.name());
                out.writeStringField("arguments", call.arguments());
                out.writeEndObject();
                out.writeEndObject();
            }
            out.writeEndArray();
        }
        out.writeEndObject();
    }

    private static void writeTextOrNull(JsonGenerator out, Optional<String> value)
            throws IOException {
        if (value.isPresent()) {
            out.writeString(value.get());
        } else {
            out.writeNull();
        }
    }

    @Override
    public String toString() {
        return "AiAnswer[" + toolCalls.size() + "]";
    }
}
