package docvault.gateway;

import com.fasterxml.jackson.core.JsonGenerator;
import docvault.gateway.AiMessage.Image;
import docvault.gateway.AiMessage.Part;
import docvault.gateway.AiMessage.Text;
import docvault.gateway.AiMessage.ToolCall;
import docvault.gateway.AiRequest.AnswerFormat;
import docvault.gateway.AiRequest.Schema;
import docvault.gateway.AiRequest.ToolChoice;
import docvault.gateway.AiRequest.ToolRule;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Optional;
import java.util.Set;

/**
 * Writes the new request for the provider (docs/spec/04, section 19.3). It takes only the typed
 * object, the model of the job and our own tool definitions, so no byte of the sandbox comes along.
 */
final class AiRequestWriter {

    private final JsonGenerator out;
    private final AiToolDefinitions definitions;

    private AiRequestWriter(JsonGenerator out, AiToolDefinitions definitions) {
        this.out = out;
        this.definitions = definitions;
    }

    static byte[] write(AiRequest request, String model, AiToolDefinitions definitions)
            throws IOException {
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        try (JsonGenerator out = StrictJson.writer(text)) {
            new AiRequestWriter(out, definitions).request(request, model);
        }
        return text.toByteArray();
    }

    private void request(AiRequest request, String model) throws IOException {
        out.writeStartObject();
        out.writeStringField("model", model);
        out.writeArrayFieldStart("messages");
        for (AiMessage message : request.messages()) {
            message(message);
        }
        out.writeEndArray();
        out.writeNumberField(StrictJson.nameOf(request.outputField()), request.maxOutputTokens());
        if (request.temperature().isPresent()) {
            out.writeNumberField("temperature", request.temperature().get());
        }
        if (request.answerFormat().isPresent()) {
            answerFormat(request.answerFormat().get());
        }
        if (!request.tools().isEmpty()) {
            tools(request.tools());
        }
        if (request.toolChoice().isPresent()) {
            toolChoice(request.toolChoice().get());
        }
        if (request.oneToolCall()) {
            out.writeBooleanField("parallel_tool_calls", false);
        }
        // Always: at least one provider streams when the field is missing.
        out.writeBooleanField("stream", false);
        out.writeEndObject();
    }

    private void message(AiMessage message) throws IOException {
        out.writeStartObject();
        out.writeStringField("role", StrictJson.nameOf(message.role()));
        if (message.text().isPresent()) {
            out.writeStringField("content", message.text().get());
        } else if (!message.parts().isEmpty()) {
            out.writeArrayFieldStart("content");
            for (Part part : message.parts()) {
                part(part);
            }
            out.writeEndArray();
        }
        if (!message.toolCalls().isEmpty()) {
            out.writeArrayFieldStart("tool_calls");
            for (ToolCall call : message.toolCalls()) {
                toolCall(call);
            }
            out.writeEndArray();
        }
        if (message.toolCallId().isPresent()) {
            out.writeStringField("tool_call_id", message.toolCallId().get());
        }
        out.writeEndObject();
    }

    private void part(Part part) throws IOException {
        out.writeStartObject();
        switch (part) {
            case Text text -> {
                out.writeStringField("type", "text");
                out.writeStringField("text", text.text());
            }
            case Image image -> {
                out.writeStringField("type", "image_url");
                out.writeObjectFieldStart("image_url");
                out.writeStringField("url", image.type().prefix() + image.base64());
                if (image.detail().isPresent()) {
                    out.writeStringField("detail", StrictJson.nameOf(image.detail().get()));
                }
                out.writeEndObject();
            }
        }
        out.writeEndObject();
    }

    private void toolCall(ToolCall call) throws IOException {
        out.writeStartObject();
        out.writeStringField("id", call.id());
        out.writeStringField("type", "function");
        out.writeObjectFieldStart("function");
        out.writeStringField("name", StrictJson.nameOf(call.tool()));
        out.writeStringField("arguments", call.arguments());
        out.writeEndObject();
        out.writeEndObject();
    }

    private void answerFormat(AnswerFormat format) throws IOException {
        out.writeObjectFieldStart("response_format");
        out.writeStringField("type", StrictJson.nameOf(format.type()));
        Optional<Schema> schema = format.schema();
        if (schema.isPresent()) {
            out.writeObjectFieldStart("json_schema");
            out.writeStringField("name", schema.get().name());
            out.writeBooleanField("strict", schema.get().strict());
            out.writeFieldName("schema");
            // The reader wrote this text itself, token by token.
            out.writeRawValue(schema.get().json());
            out.writeEndObject();
        }
        out.writeEndObject();
    }

    private void tools(Set<AiTool> tools) throws IOException {
        out.writeArrayFieldStart("tools");
        for (AiTool tool : AiTool.values()) {
            if (tools.contains(tool)) {
                out.writeStartObject();
                out.writeStringField("type", "function");
                out.writeFieldName("function");
                out.writeRawValue(definitions.of(tool));
                out.writeEndObject();
            }
        }
        out.writeEndArray();
    }

    private void toolChoice(ToolChoice choice) throws IOException {
        switch (choice) {
            case ToolRule rule -> out.writeStringField("tool_choice", StrictJson.nameOf(rule));
            case AiTool tool -> {
                out.writeObjectFieldStart("tool_choice");
                out.writeStringField("type", "function");
                out.writeObjectFieldStart("function");
                out.writeStringField("name", StrictJson.nameOf(tool));
                out.writeEndObject();
                out.writeEndObject();
            }
        }
    }
}
