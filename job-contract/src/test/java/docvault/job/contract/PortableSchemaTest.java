package docvault.job.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import java.io.IOException;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** T-JOB-10: the schemas that go to a provider use only the portable keywords. */
@Covers({"FR-60", "NFR-27"})
class PortableSchemaTest {

    @Test
    void theToolsArePortable() throws IOException {
        JsonNode tools = ContractFiles.schemaText("tools.json");

        assertEquals(5, tools.size());
        for (JsonNode tool : tools) {
            assertEquals(Set.of(), PortableSchema.faults(tool.path("parameters")));
        }
    }

    @Test
    void theAnswerIsPortable() throws IOException {
        assertEquals(Set.of(), PortableSchema.faults(answer()));
    }

    /** Each fault is planted in the text of a statement, so the search goes into each level. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "oneOf      | [{\"type\": \"string\"}]",
                "anyOf      | [{\"type\": \"string\"}]",
                "minLength  | 1",
                "maximum    | 1",
                "maxItems   | 1",
                "pattern    | \"a\"",
                "format     | \"date\"",
                "$ref       | \"#\"",
            })
    void anotherKeywordIsRefused(String keyword, String value) throws IOException {
        JsonNode schema = answer();
        ((ObjectNode) schema.at("/properties/statements/items/properties/text"))
                .set(keyword, ContractFiles.json(value));

        assertEquals(
                Set.of("/statements/items/text unknown keyword " + keyword),
                PortableSchema.faults(schema));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                // An optional property.
                "required             | [\"type\", \"text\", \"citations\"]",
                "required             | []",
                "additionalProperties | true",
                "additionalProperties | {\"type\": \"string\"}",
                "type                 | [\"object\", \"string\"]",
                "type                 | \"null\"",
            })
    void anotherShapeIsRefused(String keyword, String value) throws IOException {
        JsonNode schema = answer();
        ((ObjectNode) schema.at("/properties/statements/items"))
                .set(keyword, ContractFiles.json(value));

        assertEquals(Set.of("/statements/items " + keyword), PortableSchema.faults(schema));
    }

    @Test
    void aListOfAPropertyThatCanBeMissingHasNull() {
        String schema = "{\"type\": [\"string\", \"null\"], \"enum\": [\"a\"%s]}";

        assertEquals(
                Set.of(" enum"),
                PortableSchema.faults(ContractFiles.json(schema.formatted(""))));
        assertEquals(
                Set.of(),
                PortableSchema.faults(ContractFiles.json(schema.formatted(", null"))));
    }

    @Test
    void aMissingPartIsRefused() {
        assertEquals(
                Set.of(" additionalProperties", "/a no object", "/b/items no object", "/c type"),
                PortableSchema.faults(
                        ContractFiles.json(
                                """
                                {
                                  "type": "object",
                                  "required": ["a", "b", "c"],
                                  "properties": { "a": true, "b": { "type": "array" }, "c": {} }
                                }
                                """)));
    }

    /** The control: the name of a property is no keyword. */
    @Test
    void aPropertyCanHaveTheNameOfAKeyword() {
        assertEquals(
                Set.of(),
                PortableSchema.faults(
                        ContractFiles.json(
                                """
                                {
                                  "type": "object",
                                  "additionalProperties": false,
                                  "required": ["oneOf"],
                                  "properties": { "oneOf": { "type": ["string", "null"] } }
                                }
                                """)));
    }

    private static JsonNode answer() throws IOException {
        return ContractFiles.schemaText("agent-answer.json");
    }
}
