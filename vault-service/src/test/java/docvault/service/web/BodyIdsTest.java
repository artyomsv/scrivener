package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** An ID of a body or of a query is found, wherever it stands. */
@Covers("NFR-14")
class BodyIdsTest {

    private static final String ID = "{testRecord}";

    /** A record that holds itself, as the file writes it. */
    private static final JsonObject SCHEMAS =
            json(
                    "{'Node': {'properties': {'id': {'$ref': '#/x/UUID'},"
                            + " 'child': {'$ref': '#/x/Node'}}},"
                            + " 'UUID': {'type': 'string', 'format': 'uuid'}}");

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "text | {'text': {'format': 'uuid'}}",
                "text | {'text': {'$ref': '#/x/UUID'}}",
                "recordId | {'recordId': {}}",
                "text[] | {'text': {'items': {'format': 'uuid'}}}",
                "text[] | {'text': {'additionalProperties': {'format': 'uuid'}}}",
                "text | {'text': {'anyOf': [{'format': 'uuid'}, {'type': 'null'}]}}",
                "text.recordId | {'text': {'allOf': [{'properties': {'recordId': {}}}]}}",
                "text.id | {'text': {'$ref': '#/x/Node'}}"
            })
    void anIdDeepInTheBodyIsFound(String field, String fields) {
        assertEquals(Set.of(), open("{'text': {}}", Map.of()));
        assertEquals(Set.of(field), open(fields, Map.of()));
    }

    @Test
    void anIdOfTheRightKindIsEnough() {
        String ids = "{'recordIds': {'items': {'$ref': '#/x/UUID'}}}";
        String node = "{'node': {'$ref': '#/x/Node'}}";

        assertEquals(Set.of(), open(ids, Map.of("recordIds", List.of(ID))));
        assertEquals(Set.of(), open(node, Map.of("node", Map.of("id", ID))));
        assertEquals(
                Set.of("node.child.id"),
                open(node, Map.of("node", Map.of("id", ID, "child", Map.of()))));
    }

    /** A fixed UUID is the record of nobody, so B would never send an ID of A there. */
    @Test
    void aFixedValueIsOnlyGoodForAnIdThatIsAWord() {
        Map<String, Object> body = Map.of("text", "TEST-id", "typeId", "TEST-type");

        assertEquals(Set.of("text"), open("{'text': {'format': 'uuid'}, 'typeId': {}}", body));
    }

    /** The two forms of a place can have different fields. */
    @Test
    void oneElementWithTheIdIsEnough() {
        String fields =
                "{'places': {'items': {'properties': {'aId': {'format': 'uuid'},"
                        + " 'bId': {'format': 'uuid'}}}}}";
        Map<String, String> first = Map.of("aId", ID);
        Map<String, String> second = Map.of("bId", ID);

        assertEquals(Set.of(), open(fields, Map.of("places", List.of(first, second))));
        assertEquals(Set.of("places[].bId"), open(fields, Map.of("places", List.of(first, first))));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{'name': 'documentId', 'in': 'query', 'schema': {'type': 'string'}}",
                "{'name': 'after', 'in': 'query', 'schema': {'$ref': '#/x/UUID'}}",
                "{'name': 'after', 'in': 'query', 'schema': {'items': {'format': 'uuid'}}}"
            })
    void anIdInTheQueryIsFound(String parameter) {
        assertEquals(1, withParameter(parameter).idsInTheQuery().size());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{'name': 'after', 'in': 'query', 'schema': {'type': 'string'}}",
                "{'name': 'documentId', 'in': 'path', 'schema': {'format': 'uuid'}}"
            })
    void anotherParameterIsNoIdInTheQuery(String parameter) {
        assertEquals(List.of(), withParameter(parameter).idsInTheQuery());
    }

    private static Set<String> open(String fields, Map<String, Object> body) {
        return operation(
                        "{'requestBody': {'content': {'application/json': {'schema':"
                                + " {'properties': "
                                + fields
                                + "}}}}}")
                .openIds(body);
    }

    private static ApiOperation withParameter(String parameter) {
        return operation("{'parameters': [" + parameter + "]}");
    }

    private static ApiOperation operation(String content) {
        return new ApiOperation("testBody", "POST", "/api/test", json(content), SCHEMAS);
    }

    private static JsonObject json(String text) {
        return new JsonObject(text.replace('\'', '"'));
    }
}
