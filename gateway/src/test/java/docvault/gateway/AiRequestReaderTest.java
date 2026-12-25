package docvault.gateway;

import static docvault.gateway.AiSample.assertRefused;
import static docvault.gateway.AiSample.read;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.gateway.AiMessage.Detail;
import docvault.gateway.AiMessage.Image;
import docvault.gateway.AiMessage.ImageType;
import docvault.gateway.AiMessage.Role;
import docvault.gateway.AiMessage.Text;
import docvault.gateway.AiMessage.ToolCall;
import docvault.gateway.AiRefusedException.Reason;
import docvault.gateway.AiRequest.AnswerFormat;
import docvault.gateway.AiRequest.FormatType;
import docvault.gateway.AiRequest.OutputField;
import docvault.gateway.AiRequest.Schema;
import docvault.gateway.AiRequest.ToolRule;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-GTW-01: the field table of part 04, section 19.3. All that is not in it is refused. */
@Covers("NFR-27")
class AiRequestReaderTest {

    private static final String CAP = "\"max_tokens\": 1";

    @Test
    void eachPermittedPartOfAMessageIsTakenOver() throws Exception {
        AiRequest request = read(AiSample.all());

        assertEquals(
                List.of(
                        message(Role.SYSTEM, "TEST-rules"),
                        new AiMessage(
                                Role.USER,
                                Optional.empty(),
                                List.of(
                                        new Text("TEST-question"),
                                        new Image(ImageType.PNG, "VEVT", Optional.of(Detail.LOW))),
                                List.of(),
                                Optional.empty()),
                        new AiMessage(
                                Role.ASSISTANT,
                                Optional.of("TEST-thought"),
                                List.of(),
                                List.of(new ToolCall("TEST-1", AiTool.CALCULATE, "{}")),
                                Optional.empty()),
                        new AiMessage(
                                Role.TOOL,
                                Optional.of("CHF 0.01"),
                                List.of(),
                                List.of(),
                                Optional.of("TEST-1"))),
                request.messages());
    }

    @Test
    void eachPermittedSettingIsTakenOver() throws Exception {
        AiRequest request = read(AiSample.all());

        assertEquals(OutputField.MAX_TOKENS, request.outputField());
        assertEquals(4096, request.maxOutputTokens());
        assertEquals(Optional.of(0.0), request.temperature());
        String schema = "{\"$defs\":{\"a\":{\"type\":\"null\"}},\"$ref\":\"#/$defs/a\"}";
        assertEquals(
                Optional.of(
                        new AnswerFormat(
                                FormatType.JSON_SCHEMA,
                                Optional.of(new Schema("TEST-answer", true, schema)))),
                request.answerFormat());
        // Of the definition, nothing but the name can go on.
        assertEquals(Set.of(AiTool.CALCULATE), request.tools());
        assertEquals(Optional.of(AiTool.CALCULATE), request.toolChoice());
        assertTrue(request.oneToolCall());
    }

    @Test
    void theOtherFieldsCanBeMissing() throws Exception {
        AiRequest request = read(AiSample.request("\"max_completion_tokens\": 1"));

        assertEquals(List.of(message(Role.USER, "TEST-question")), request.messages());
        assertEquals(OutputField.MAX_COMPLETION_TOKENS, request.outputField());
        assertEquals(1, request.maxOutputTokens());
        assertEquals(Optional.empty(), request.temperature());
        assertEquals(Optional.empty(), request.answerFormat());
        assertEquals(Set.of(), request.tools());
        assertEquals(Optional.empty(), request.toolChoice());
        assertFalse(request.oneToolCall());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"temperature\": 1",
                "\"temperature\": 0.5",
                "\"response_format\": {\"type\": \"text\"}",
                "\"response_format\": {\"type\": \"json_object\"}",
                "\"response_format\": {\"json_schema\": {\"schema\": {}, \"name\": \"a\"},"
                        + " \"type\": \"json_schema\"}",
                "\"tool_choice\": \"auto\"",
                "\"tool_choice\": \"none\"",
                "\"tool_choice\": \"required\"",
            })
    void eachPermittedValueWorks(String field) throws Exception {
        assertEquals(1, read(AiSample.request(CAP + ", " + field)).messages().size());
    }

    @Test
    void aRuleForToolsIsTakenOver() throws Exception {
        AiRequest request = read(AiSample.request(CAP + ", \"tool_choice\": \"required\""));

        assertEquals(Optional.of(ToolRule.REQUIRED), request.toolChoice());
    }

    @Test
    void allFiveToolsWorkAndNoSixth() throws Exception {
        List<String> names =
                List.of("list_documents", "read_document", "search_corpus", "calculate", "propose");
        String five = String.join(", ", names.stream().map(AiRequestReaderTest::tool).toList());

        assertEquals(Set.of(AiTool.values()), read(withTools(five)).tools());
        for (String sixth : List.of("TEST_tool", "calculate", "CALCULATE", "")) {
            assertRefused(Reason.FIELD, withTools(five + ", " + tool(sixth)));
        }
    }

    @Test
    void aJobWithoutToolsGetsNone() {
        AiRefusedException refused =
                assertThrows(
                        AiRefusedException.class,
                        () -> read(withTools(tool("calculate")), AiSample.READING));

        assertEquals(Reason.FIELD, refused.reason());
    }

    static Set<String> kinds() {
        return AiSample.SCHEMA.keySet();
    }

    /** With values of each type: a field that got through would accept one of them. */
    @ParameterizedTest
    @MethodSource("kinds")
    void eachUnknownFieldIsRefusedOnEachLevel(String kind) {
        List<String> names = AiSample.unknownFields(kind);
        assertTrue(names.size() > 40, names::toString);
        for (String name : names) {
            for (String value : List.of("0", "\"TEST-\"", "false", "null", "{}", "[]")) {
                String field = "\"" + name + "\": " + value;
                assertRefused(Reason.FIELD, AiSample.with(kind, field));
            }
        }
    }

    /** The control of the test above: a field in a free place is no fault of the sample. */
    @Test
    void aSchemaAndAThrownAwayDefinitionHaveFreeNames() throws Exception {
        String free = AiSample.all().replace("\"$defs\": {", "\"TEST_field\": [], \"$defs\": {");

        assertEquals(4, read(free).messages().size());
    }

    @ParameterizedTest
    @MethodSource("kinds")
    void aDoubleFieldIsRefusedOnEachLevel(String kind) {
        for (String name : AiSample.SCHEMA.get(kind)) {
            for (String value : List.of("0", "\"TEST-model\"", "false", "\"function\"")) {
                assertRefused(AiSample.with(kind, "\"" + name + "\": " + value));
            }
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"max_tokens\": 1, \"max_tokens\": 1",
                "\"max_tokens\": 1, \"m\\u0061x_tokens\": 1",
                "\"max_tokens\": 1, \"model\": \"TEST-model\"",
                "\"max_tokens\": 1, \"response_format\": {\"type\": \"json_schema\","
                        + " \"json_schema\": {\"name\": \"a\", \"schema\": {\"a\": 0, \"a\": 0}}}",
                "\"max_tokens\": 1, \"tools\": [{\"type\": \"function\", \"function\":"
                        + " {\"name\": \"calculate\", \"parameters\": {\"a\": 0, \"a\": 0}}}]",
            })
    void aDoubleKeyIsRefused(String fields) {
        assertRefused(Reason.FIELD, AiSample.request(fields));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "\"max_tokens\": 1, \"max_completion_tokens\": 1",
                "\"max_tokens\": 0",
                "\"max_tokens\": -1",
                "\"max_tokens\": 1.0",
                "\"max_tokens\": \"1\"",
                "\"max_tokens\": null",
                "\"max_tokens\": 1, \"temperature\": 1.01",
                "\"max_tokens\": 1, \"temperature\": -0.01",
                "\"max_tokens\": 1, \"temperature\": 1e999",
                "\"max_tokens\": 1, \"temperature\": \"0\"",
                "\"max_tokens\": 1, \"response_format\": \"text\"",
                "\"max_tokens\": 1, \"response_format\": {}",
                "\"max_tokens\": 1, \"response_format\": {\"type\": \"TEXT\"}",
                "\"max_tokens\": 1, \"response_format\": {\"type\": \"json_schema\"}",
                "\"max_tokens\": 1, \"response_format\": {\"type\": \"text\","
                        + " \"json_schema\": {\"name\": \"a\", \"schema\": {}}}",
                "\"max_tokens\": 1, \"response_format\": {\"type\": \"json_schema\","
                        + " \"json_schema\": {\"name\": \"a\"}}",
                "\"max_tokens\": 1, \"response_format\": {\"type\": \"json_schema\","
                        + " \"json_schema\": {\"name\": \"a b\", \"schema\": {}}}",
                "\"max_tokens\": 1, \"response_format\": {\"type\": \"json_schema\","
                        + " \"json_schema\": {\"schema\": {}}}",
                "\"max_tokens\": 1, \"tools\": []",
                "\"max_tokens\": 1, \"tools\": [{\"type\": \"web_search\"}]",
                "\"max_tokens\": 1, \"tools\": [{\"type\": \"custom\","
                        + " \"function\": {\"name\": \"calculate\"}}]",
                "\"max_tokens\": 1, \"tools\": [{\"function\": {\"name\": \"calculate\"}}]",
                "\"max_tokens\": 1, \"tools\": [{\"type\": \"function\", \"function\": {}}]",
                "\"max_tokens\": 1, \"tool_choice\": \"calculate\"",
                "\"max_tokens\": 1, \"tool_choice\": \"any\"",
                "\"max_tokens\": 1, \"tool_choice\": {\"type\": \"function\","
                        + " \"function\": {\"name\": \"TEST_tool\"}}",
                "\"max_tokens\": 1, \"parallel_tool_calls\": true",
                "\"max_tokens\": 1, \"n\": 2",
                "\"max_tokens\": 1, \"n\": 1.0",
                "\"max_tokens\": 1, \"stream\": true",
                "\"max_tokens\": 1, \"stream\": null",
            })
    void aWrongValueIsRefused(String fields) {
        String request = fields.isEmpty() ? AiSample.request("\"n\": 1") : AiSample.request(fields);
        assertRefused(Reason.FIELD, request);
    }

    @Test
    void anotherModelOrALargerCapIsRefused() throws Exception {
        assertEquals(4096, read(AiSample.request("\"max_tokens\": 4096")).maxOutputTokens());
        assertRefused(Reason.MODEL, AiSample.request("\"max_tokens\": 4097"));
        assertRefused(Reason.MODEL, AiSample.request("\"max_completion_tokens\": 4097"));
        assertRefused(Reason.MODEL, AiSample.request("\"max_tokens\": 99999999999999999999"));

        String good = AiSample.request(CAP);
        assertRefused(Reason.MODEL, good.replace("TEST-model", "TEST-other"));
        assertRefused(Reason.MODEL, good.replace("TEST-model", "test-model"));
        assertRefused(Reason.MODEL, good.replace("\"model\": \"TEST-model\", ", ""));
        assertRefused(Reason.FIELD, good.replace("\"TEST-model\"", "0"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "null", "[]", "TEST-", "{", "{\"model\": \"TEST-model\""})
    void whatIsNoWholeObjectIsRefused(String text) {
        assertRefused(Reason.FIELD, text);
    }

    @Test
    void nothingComesAfterTheObject() {
        assertRefused(Reason.FIELD, AiSample.all() + "{}");
        assertRefused(Reason.FIELD, AiSample.all() + "TEST-");
    }

    /** Else a line of a log or an error could show a document. */
    @Test
    void noTextShowsTheContent() throws Exception {
        String canary = AiSample.all().replace("TEST-", "CANARY-").replace("CANARY-model", "a");
        AiRequest request = read(canary, new AiJob("a", AiSample.AGENT.tools(), 4096));

        String shown =
                request
                        + request.messages().toString()
                        + request.messages().get(1).parts()
                        + request.messages().get(2).toolCalls()
                        + request.answerFormat()
                        + request.answerFormat().orElseThrow().schema();
        assertFalse(shown.contains("CANARY"), shown);
        assertFalse(shown.contains("VEVT"), shown);

        AiRefusedException refused =
                assertThrows(
                        AiRefusedException.class,
                        () -> read(AiSample.with("request", "\"CANARY-name\": CANARY")));
        assertEquals("Refused: FIELD", refused.getMessage());
        assertNull(refused.getCause());
    }

    private static AiMessage message(Role role, String text) {
        return new AiMessage(role, Optional.of(text), List.of(), List.of(), Optional.empty());
    }

    private static String tool(String name) {
        return "{\"type\": \"function\", \"function\": {\"name\": \"" + name + "\"}}";
    }

    private static String withTools(String tools) {
        return AiSample.request(CAP + ", \"tools\": [" + tools + "]");
    }
}
