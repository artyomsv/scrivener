package docvault.gateway;

import static docvault.gateway.AiSample.assertRefused;
import static docvault.gateway.AiSample.read;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.gateway.AiMessage.ToolCall;
import docvault.gateway.AiRefusedException.Reason;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-GTW-01: the messages of an AI request, with their images and tool calls. */
@Covers("NFR-27")
class AiMessageReaderTest {

    private static final String IMAGE_FIELD =
            "\"image_url\": {\"url\": \"" + AiSample.IMAGE + "\"}";

    static Stream<String> wrongMessages() {
        return Stream.of(
                "",
                "\"TEST-\"",
                "{\"content\": \"a\"}",
                "{\"role\": \"developer\", \"content\": \"a\"}",
                "{\"role\": \"User\", \"content\": \"a\"}",
                "{\"role\": \"user\"}",
                "{\"role\": \"user\", \"content\": null}",
                "{\"role\": \"user\", \"content\": []}",
                "{\"role\": \"user\", \"content\": [\"a\"]}",
                "{\"role\": \"user\", \"content\": [{\"type\": \"text\"}]}",
                "{\"role\": \"user\", \"content\": [{\"text\": \"a\"}]}",
                "{\"role\": \"user\", \"content\": [{\"type\": \"file\"}]}",
                "{\"role\": \"user\", \"content\": [{\"type\": \"image_url\"}]}",
                part("text", "\"text\": \"a\", " + IMAGE_FIELD),
                part("image_url", "\"text\": \"a\", " + IMAGE_FIELD),
                "{\"role\": \"user\", \"content\": \"a\", \"tool_call_id\": \"a\"}",
                "{\"role\": \"tool\", \"content\": \"a\"}",
                "{\"role\": \"assistant\"}",
                "{\"role\": \"assistant\", \"tool_calls\": []}",
                "{\"role\": \"user\", \"content\": \"a\", \"tool_calls\": [" + call("a") + "]}",
                "{\"role\": \"assistant\", \"tool_calls\": [" + call("a".repeat(65)) + "]}",
                "{\"role\": \"assistant\", \"tool_calls\": ["
                        + call("a").replace("propose", "TEST_tool")
                        + "]}",
                "{\"role\": \"assistant\", \"tool_calls\": ["
                        + call("a").replace("\"{}\"", "{}")
                        + "]}",
                "{\"role\": \"assistant\", \"tool_calls\": ["
                        + call("a").replace("\"type\": \"function\", ", "")
                        + "]}");
    }

    private static String part(String type, String fields) {
        return "{\"role\": \"user\", \"content\": [{\"type\": \"" + type + "\", " + fields + "}]}";
    }

    @ParameterizedTest
    @MethodSource("wrongMessages")
    void aWrongMessageIsRefused(String message) {
        assertRefused(Reason.FIELD, AiSample.messages(message));
    }

    /** The role can come last, and a turn with a tool call needs no text. */
    @Test
    void aTurnWithOnlyAToolCallWorks() throws Exception {
        String turn = "{\"tool_calls\": [" + call("a".repeat(64)) + "], \"role\": \"assistant\"}";

        AiMessage message = read(AiSample.messages(turn)).messages().getFirst();

        assertEquals(Optional.empty(), message.text());
        assertEquals(
                List.of(new ToolCall("a".repeat(64), AiTool.PROPOSE, "{}")), message.toolCalls());
    }

    private static String call(String id) {
        return "{\"id\": \""
                + id
                + "\", \"type\": \"function\", \"function\":"
                + " {\"name\": \"propose\", \"arguments\": \"{}\"}}";
    }

    @Test
    void theNumberOfMessagesIsLimited() throws Exception {
        String message = "{\"role\": \"user\", \"content\": \"a\"}";
        String most = (message + ",").repeat(199) + message;

        assertEquals(200, read(AiSample.messages(most)).messages().size());
        assertRefused(Reason.FIELD, AiSample.messages(most + "," + message));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://example.invalid/TEST.png",
                "http://example.invalid/TEST.png",
                "file:///TEST.png",
                "",
                "data:image/png,VEVT",
                "data:image/gif;base64,VEVT",
                "data:image/svg+xml;base64,VEVT",
                "data:application/pdf;base64,VEVT",
                "DATA:image/png;base64,VEVT",
                " data:image/png;base64,VEVT",
                "data:image/png;base64,",
                "data:image/png;base64,VEV",
                "data:image/png;base64,VEV_",
                "data:image/png;base64,VE VT",
                "data:image/png;base64,====",
            })
    void onlyAWholeImageInTheRequestWorks(String url) throws Exception {
        assertEquals(1, read(AiSample.image(AiSample.IMAGE)).messages().size());
        assertEquals(1, read(AiSample.image("data:image/jpeg;base64,VEVTVA==")).messages().size());

        assertRefused(Reason.FIELD, AiSample.image(url));
    }

    @Test
    void theSizeOfAnImageIsLimited() throws Exception {
        assertEquals(1, read(AiSample.image(imageOf(2_000_000))).messages().size());
        assertRefused(Reason.FIELD, AiSample.image(imageOf(2_000_001)));
        assertRefused(Reason.FIELD, AiSample.image(imageOf(3_000_000)));
    }

    private static String imageOf(int bytes) {
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(new byte[bytes]);
    }
}
