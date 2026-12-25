package docvault.job.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.networknt.schema.Schema;
import docvault.arch.Covers;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;

/** T-JOB-10: the answer of the model and the result of an agent run, as part 06 describes them. */
@Covers("FR-60")
class AgentResultTest {

    private static final String RESULT = "agent-result.schema.json";
    private static final String ID = "\"00000000-0000-4000-8000-000000000001\"";
    private static final String CITATION =
            "{\"sourceVersionId\": " + ID + ", \"page\": 1, \"quote\": \"TEST-quote with 0.01\"}";

    @Test
    void theAnswerIsTheOneOfTheSpecification() throws IOException {
        assertEquals(
                block("### 11.1 What the model returns"),
                ContractFiles.schemaText("agent-answer.json"));
    }

    @Test
    void theSampleOfTheSpecificationPasses() throws IOException {
        JsonNode sample = block("### 11.2 What the sandbox sends (`agent-result`, version 1)");

        assertEquals(Set.of(), ContractFiles.faults(ContractFiles.schema(RESULT), sample));
        assertEquals(
                Set.copyOf(sample.propertyNames()),
                Set.copyOf(schema().at("/properties").propertyNames()));
    }

    /** The two files of the model and the result must know the same names. */
    @Test
    void theNamesAreThoseOfTheAnswerAndTheTools() throws IOException {
        JsonNode answer = ContractFiles.schemaText("agent-answer.json");
        JsonNode tools = ContractFiles.schemaText("tools.json");
        JsonNode calculate = tools.get(3).at("/parameters/properties");

        assertEquals(
                texts(answer.at("/properties/statements/items/properties/type/enum")),
                texts(schema().at("/$defs/statement/properties/type/enum")));
        assertEquals(
                texts(calculate.at("/operation/enum")),
                texts(schema().at("/$defs/calculation/properties/operation/enum")));
        assertEquals(
                texts(calculate.at("/roundTo/enum")),
                texts(schema().at("/$defs/calculation/properties/roundTo/enum")));
        assertEquals(
                texts(tools.get(4).at("/parameters/properties/kind/enum")),
                texts(schema().at("/$defs/proposal/properties/kind/enum")));
    }

    @Test
    void theLimitsAreThoseOfTheSpecification() throws IOException {
        JsonNode quote = schema().at("/$defs/citation/properties/quote");
        String limits =
                String.format(
                        Locale.ROOT,
                        "%d / %d / %d to %d",
                        schema().at("/properties/statements/maxItems").asInt(),
                        schema().at("/properties/proposals/maxItems").asInt(),
                        quote.path("minLength").asInt(),
                        quote.path("maxLength").asInt());
        String expected =
                SpecTable.rows(SpecTable.read("README.md"), "## 14. Limits", "| No. |").stream()
                        .filter(row -> row.getFirst().equals("L58"))
                        .map(row -> row.get(2))
                        .findFirst()
                        .orElseThrow();

        assertEquals(expected, limits);
        int calculations = schema().at("/properties/calculations/maxItems").asInt();
        assertEquals(JobLimits.MAX_TOOL_CALLS, calculations);
    }

    @Test
    void theLimitsOfAStatementAreThoseOfTheSpecification() throws IOException {
        JsonNode statement = schema().at("/$defs/statement/properties");
        String limits =
                String.format(
                        Locale.ROOT,
                        "%,d characters per text, %d citations per rule, %d amounts per statement",
                        statement.at("/text/maxLength").asInt(),
                        statement.at("/citations/maxItems").asInt(),
                        statement.at("/amounts/maxItems").asInt());

        assertTrue(SpecTable.read("06-ai-analyst.md").contains(limits), limits);
    }

    @Test
    void aTextCanHaveLinesAndTabs() {
        assertEquals(Set.of(), faults("text", "\"TEST-\\t\\n\\u00e4\""));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "valueId     | " + ID,
                "calculation | \"c1\"",
                "number      | \"366\"",
                "number      | \"0.01\", \"citation\": " + CITATION,
                "number      | \"0.01\", \"unit\": \"%\", \"citation\": " + CITATION,
            })
    void eachOriginOfAnOperandPasses(String field, String rest) {
        assertEquals(Set.of(), faults("operand", object(field, rest)));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "unit        | \"CHF\"",
                "valueId     | " + ID + ", \"calculation\": \"c1\"",
                "valueId     | " + ID + ", \"number\": \"1\"",
                "valueId     | " + ID + ", \"unit\": \"CHF\"",
                "calculation | \"c1\", \"number\": \"1\"",
                "calculation | \"c1\", \"citation\": " + CITATION,
                "number      | \"1\", \"unit\": \"CHF\"",
            })
    void aMixedOrMissingOriginIsRefused(String field, String rest) {
        assertFalse(faults("operand", object(field, rest)).isEmpty());
    }

    /** A line end after the last sign would fit "$" in Java. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "calculationName | \"c0\"",
                "calculationName | \"v1\"",
                "calculationName | \"c1\\n\"",
                "decimal         | \"1e3\"",
                "decimal         | \"1 000.00\"",
                "decimal         | \".5\"",
                "decimal         | \"0.01\\n\"",
                "decimal         | 0.01",
                "unit            | \"chf\"",
                "unit            | \"\"",
                "unit            | \"%\\n\"",
                "text            | \"\"",
                "text            | \"TEST-\\u0000\"",
                "text            | \"TEST-\\u001b[0m\"",
                "text            | \"TEST-\\u007f\"",
                "text            | \"TEST-\\u0085\"",
            })
    void aValueInAnotherFormIsRefused(String form, String value) {
        assertFalse(faults(form, value).isEmpty());
    }

    private static Set<String> faults(String form, String value) {
        Schema schema = ContractFiles.schema(RESULT + "#/$defs/" + form);
        return ContractFiles.faults(schema, ContractFiles.json(value));
    }

    private static String object(String field, String rest) {
        return "{\"" + field + "\": " + rest + "}";
    }

    private static JsonNode schema() throws IOException {
        return ContractFiles.schemaText(RESULT);
    }

    /** Without null, which stands for "not given" at the model and is missing in the result. */
    private static List<String> texts(JsonNode list) {
        return list.valueStream().filter(JsonNode::isString).map(JsonNode::stringValue).toList();
    }

    /** The first JSON block after this heading. */
    private static JsonNode block(String heading) throws IOException {
        String spec = SpecTable.read("06-ai-analyst.md");
        int start = spec.indexOf(heading + "\n");
        assertFalse(start < 0, heading);
        return Pattern.compile("(?s)```json\\R(.*?)```")
                .matcher(spec.substring(start))
                .results()
                .map(found -> ContractFiles.json(found.group(1)))
                .findFirst()
                .orElseThrow();
    }
}
