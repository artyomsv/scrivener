package docvault.gateway;

import static docvault.gateway.StrictJson.require;

import docvault.gateway.AiMessage.Detail;
import docvault.gateway.AiMessage.Image;
import docvault.gateway.AiMessage.ImageType;
import docvault.gateway.AiMessage.Part;
import docvault.gateway.AiMessage.Role;
import docvault.gateway.AiMessage.Text;
import docvault.gateway.AiMessage.ToolCall;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/** Reads one message (docs/spec/04, section 19.3). */
final class AiMessageReader {

    // L19
    static final int MAX_IMAGE_BYTES = 2_000_000;

    private static final int MAX_IMAGE_TEXT = (MAX_IMAGE_BYTES + 2) / 3 * 4;
    private static final int MAX_ID = 64;

    private enum PartType {
        TEXT,
        IMAGE_URL
    }

    private final StrictJson json;

    AiMessageReader(StrictJson json) {
        this.json = json;
    }

    AiMessage message() throws IOException, AiRefusedException {
        List<Part> parts = new ArrayList<>();
        List<ToolCall> calls = new ArrayList<>();
        JsonFields fields = json.object(name -> messageField(name, parts, calls));
        Role role = fields.required("role", Role.class);
        require(calls.isEmpty() || role == Role.ASSISTANT);
        require(fields.has("content") || !calls.isEmpty());
        require(fields.has("tool_call_id") == (role == Role.TOOL));
        return new AiMessage(
                role,
                fields.optional("content", String.class),
                List.copyOf(parts),
                List.copyOf(calls),
                fields.optional("tool_call_id", String.class));
    }

    private Object messageField(String name, List<Part> parts, List<ToolCall> calls)
            throws IOException, AiRefusedException {
        return switch (name) {
            case "role" -> json.oneOf(Role.class);
            case "content" -> {
                if (json.isList()) {
                    yield json.list(() -> parts.add(part()));
                }
                yield json.text();
            }
            case "tool_calls" -> json.list(() -> calls.add(toolCall()));
            case "tool_call_id" -> json.text();
            default -> throw AiRefusedException.field();
        };
    }

    private Part part() throws IOException, AiRefusedException {
        JsonFields fields = json.object(this::partField);
        if (fields.required("type", PartType.class) == PartType.TEXT) {
            require(!fields.has("image_url"));
            return new Text(fields.required("text", String.class));
        }
        require(!fields.has("text"));
        return fields.required("image_url", Image.class);
    }

    private Object partField(String name) throws IOException, AiRefusedException {
        return switch (name) {
            case "type" -> json.oneOf(PartType.class);
            case "text" -> json.text();
            case "image_url" -> image();
            default -> throw AiRefusedException.field();
        };
    }

    private Image image() throws IOException, AiRefusedException {
        JsonFields fields = json.object(this::imageField);
        String url = fields.required("url", String.class);
        for (ImageType type : ImageType.values()) {
            if (url.startsWith(type.prefix())) {
                String base64 = url.substring(type.prefix().length());
                checkImage(base64);
                return new Image(type, base64, fields.optional("detail", Detail.class));
            }
        }
        // Each other address is refused: nobody loads a page or a file for the sandbox.
        throw AiRefusedException.field();
    }

    private Object imageField(String name) throws IOException, AiRefusedException {
        return switch (name) {
            case "url" -> json.text();
            case "detail" -> json.oneOf(Detail.class);
            default -> throw AiRefusedException.field();
        };
    }

    /** The decoder of Java also reads a text without "=" at its end, so its length is checked. */
    private static void checkImage(String base64) throws AiRefusedException {
        int length = base64.length();
        require(length > 0 && length % 4 == 0 && length <= MAX_IMAGE_TEXT);
        try {
            require(Base64.getDecoder().decode(base64).length <= MAX_IMAGE_BYTES);
        } catch (IllegalArgumentException e) {
            throw AiRefusedException.field();
        }
    }

    private ToolCall toolCall() throws IOException, AiRefusedException {
        JsonFields fields = json.object(this::toolCallField);
        String id = fields.required("id", String.class);
        require(id.length() <= MAX_ID && fields.has("type"));
        JsonFields function = fields.required("function", JsonFields.class);
        return new ToolCall(
                id,
                function.required("name", AiTool.class),
                function.required("arguments", String.class));
    }

    private Object toolCallField(String name) throws IOException, AiRefusedException {
        return switch (name) {
            case "id" -> json.text();
            case "type" -> json.oneOf(AiRequestReader.ToolType.class);
            case "function" -> json.object(this::calledField);
            default -> throw AiRefusedException.field();
        };
    }

    private Object calledField(String name) throws IOException, AiRefusedException {
        return switch (name) {
            case "name" -> json.oneOf(AiTool.class);
            case "arguments" -> json.text();
            default -> throw AiRefusedException.field();
        };
    }
}
