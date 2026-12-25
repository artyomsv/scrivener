package docvault.gateway;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

// holds content
/**
 * One message of an AI request.
 *
 * @param text the content, when it was a text and no list
 * @param parts the content, when it was a list. Both are empty only beside tool calls
 */
record AiMessage(
        Role role,
        Optional<String> text,
        List<Part> parts,
        List<ToolCall> toolCalls,
        Optional<String> toolCallId) {

    enum Role {
        SYSTEM,
        USER,
        ASSISTANT,
        TOOL
    }

    sealed interface Part {}

    // holds content
    record Text(String text) implements Part {

        @Override
        public String toString() {
            return "Text[" + text.length() + "]";
        }
    }

    // holds content
    record Image(ImageType type, String base64, Optional<Detail> detail) implements Part {

        @Override
        public String toString() {
            return "Image[" + base64.length() + "]";
        }
    }

    enum ImageType {
        JPEG,
        PNG;

        /** The start of the address. The base64 text follows. */
        String prefix() {
            return "data:image/" + name().toLowerCase(Locale.ROOT) + ";base64,";
        }
    }

    enum Detail {
        LOW,
        HIGH,
        AUTO
    }

    // holds content
    record ToolCall(String id, AiTool tool, String arguments) {

        @Override
        public String toString() {
            return "ToolCall[" + arguments.length() + "]";
        }
    }

    @Override
    public String toString() {
        return "AiMessage[" + parts.size() + ", " + toolCalls.size() + "]";
    }
}
