package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.gateway.AiRefusedException.Reason;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** T-GTW-01: half of a sign (a lone surrogate) is refused, because nobody can write it as UTF-8. */
@Covers("NFR-27")
class AiTextTest {

    private static final String SIGN = "\uD83D\uDCC4";

    @ParameterizedTest
    @ValueSource(
            strings = {
                "\\ud83d",
                "\\udcc4",
                "\\udcc4\\ud83d",
                "\\ud83d\\ud83d\\udcc4",
                "a\\ud83da"
            })
    void halfASignIsRefusedInEachText(String half) throws Exception {
        for (String request :
                new String[] {
                    AiSample.messages("{\"role\": \"user\", \"content\": \"%s\"}"),
                    AiSample.messages(
                            "{\"role\": \"user\", \"content\":"
                                    + " [{\"type\": \"text\", \"text\": \"%s\"}]}"),
                    AiSample.messages(
                            "{\"role\": \"tool\", \"content\": \"\", \"tool_call_id\": \"%s\"}"),
                    AiSample.messages(
                            "{\"role\": \"assistant\", \"tool_calls\": [{\"id\": \"a\","
                                    + " \"type\": \"function\", \"function\": {\"name\":"
                                    + " \"propose\", \"arguments\": \"%s\"}}]}"),
                    withSchema("{\"a\": \"%s\"}"),
                    withSchema("{\"a\": [{\"%s\": 0}]}"),
                    withSchema("{\"$ref\": \"#%s\"}"),
                }) {
            assertEquals(1, AiSample.read(request.formatted("\\ud83d\\udcc4")).messages().size());

            AiSample.assertRefused(Reason.FIELD, request.formatted(half));
        }
    }

    private static String withSchema(String schema) {
        return AiSample.request(
                "\"max_tokens\": 1, \"response_format\": {\"type\": \"json_schema\","
                        + " \"json_schema\": {\"name\": \"a\", \"schema\": "
                        + schema
                        + "}}");
    }

    /** The bytes that a wrong program makes of half a sign. They are no UTF-8. */
    @Test
    void halfASignInBytesIsRefusedToo() {
        String text = AiSample.messages("{\"role\": \"user\", \"content\": \"???\"}");
        byte[] request = text.getBytes(StandardCharsets.UTF_8);
        int place = text.indexOf("???");
        request[place] = (byte) 0xED;
        request[place + 1] = (byte) 0xA0;
        request[place + 2] = (byte) 0x80;

        AiRefusedException refused =
                assertThrows(
                        AiRefusedException.class,
                        () ->
                                AiRequestReader.read(
                                        new ByteArrayInputStream(request), AiSample.AGENT));

        assertEquals(Reason.FIELD, refused.reason());
    }

    /** As an escape it would have 12 bytes, and a request of 8 MiB could grow to 24. */
    @Test
    void aWholeSignGoesOutWithItsFourBytes() throws Exception {
        String message = "{\"role\": \"user\", \"content\": \"" + SIGN.repeat(10_000) + "\"}";

        ByteArrayOutputStream target = new ByteArrayOutputStream();
        AiRequestWriter.write(
                AiSample.read(AiSample.messages(message)),
                "TEST-model",
                AiToolDefinitions.load(),
                target);
        byte[] written = target.toByteArray();

        String text = new String(written, StandardCharsets.UTF_8);
        assertTrue(text.contains('"' + SIGN.repeat(10_000) + '"'), "the signs changed");
        assertArrayEquals(text.getBytes(StandardCharsets.UTF_8), written);
        assertEquals(40_000, written.length - text.replace(SIGN, "").length());
    }
}
