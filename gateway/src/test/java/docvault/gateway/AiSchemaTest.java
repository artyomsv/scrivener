package docvault.gateway;

import static docvault.gateway.AiSample.assertRefused;
import static docvault.gateway.AiSample.read;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.gateway.AiRefusedException.Reason;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** T-GTW-01: the schema of an answer is the only free text with a form of its own. */
@Covers("NFR-27")
class AiSchemaTest {

    @Test
    void theDepthIsLimited() throws Exception {
        // The schema itself is on level 4.
        assertEquals(1, read(withSchema(deep(29))).messages().size());
        assertRefused(Reason.FIELD, withSchema(deep(30)));
    }

    private static String deep(int objects) {
        return "{\"a\":".repeat(objects - 1) + "{}" + "}".repeat(objects - 1);
    }

    @Test
    void theSizeOfASchemaIsLimited() throws Exception {
        String empty = "{\"a\":\"\"}";
        String most = "a".repeat(64 * 1024 - empty.length());

        assertEquals(1, read(withSchema("{\"a\":\"" + most + "\"}")).messages().size());
        assertRefused(Reason.FIELD, withSchema("{\"a\":\"" + most + "a\"}"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"$ref\": \"https://example.invalid/TEST\"}",
                "{\"$ref\": \"TEST.json#a\"}",
                "{\"$ref\": \"\"}",
                "{\"$ref\": {}}",
                "{\"a\": [{\"b\": {\"\\u0024ref\": \"//example.invalid\"}}]}",
                "[]",
                "true",
            })
    void aSchemaPointsOnlyIntoItself(String schema) throws Exception {
        String inside = withSchema("{\"a\": [{\"$ref\": \"#\"}, {\"$ref\": \"#/a\"}, 0.10, null]}");
        assertEquals(1, read(inside).messages().size());

        assertRefused(Reason.FIELD, withSchema(schema));
    }

    private static String withSchema(String schema) {
        return AiSample.request(
                "\"max_tokens\": 1, \"response_format\": {\"type\": \"json_schema\", \"json_schema\":"
                        + " {\"name\": \"a\", \"schema\": "
                        + schema
                        + "}}");
    }
}
