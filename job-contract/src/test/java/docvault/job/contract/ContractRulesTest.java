package docvault.job.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.networknt.schema.Schema;
import docvault.arch.Covers;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** T-JOB-10: the rules that the samples do not show, and the names of part 04. */
@Covers("NFR-24")
class ContractRulesTest {

    private static final String KEY = "TEST-" + "A".repeat(38);
    private static final String ID = "00000000-0000-4000-8000-000000000001";
    private static final String SPEC = "04-jobs-and-sandbox.md";

    @ParameterizedTest
    @ValueSource(strings = {"UPLOAD", "PAGE_SET", "PAGE_IMAGE", "CORPUS_RELEASE"})
    void eachKindOfInputPasses(String kind) {
        assertEquals(Set.of(), faultsOfInput(input(kind)));
    }

    @ParameterizedTest
    @CsvSource({
        "UPLOAD, dataKey",
        "UPLOAD, recordId",
        "PAGE_SET, formatVersion",
        "PAGE_SET, pages",
        "PAGE_IMAGE, pages",
        "CORPUS_RELEASE, sha256",
    })
    void anInputWithoutAFieldOfItsKindIsRefused(String kind, String field) {
        ObjectNode input = input(kind);
        input.remove(field);

        assertEquals(Set.of("required "), faultsOfInput(input));
    }

    /** Only the public release is not locked, and a public file has no key. */
    @ParameterizedTest
    @CsvSource({
        "UPLOAD, lock, NONE",
        "PAGE_SET, lock, NONE",
        "CORPUS_RELEASE, lock, STREAM",
        "CORPUS_RELEASE, dataKey, TEST-AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
        "CORPUS_RELEASE, recordId, " + ID,
    })
    void aWrongLockOrKeyIsRefused(String kind, String field, String value) {
        ObjectNode input = input(kind);
        input.put(field, value);

        assertFalse(faultsOfInput(input).isEmpty());
    }

    @Test
    void onlyInputsWithPagesNamePages() {
        ObjectNode input = input("UPLOAD");
        input.set("pages", ContractFiles.json("{\"firstPage\": 1, \"lastPage\": 1}"));

        assertFalse(faultsOfInput(input).isEmpty());
    }

    @ParameterizedTest
    @CsvSource({
        "id, 00000000-0000-4000-8000-00000000000A",
        "id, 00000000000040008000000000000001",
        "key, TEST-AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAB",
        "key, TEST+AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
        "key, TEST-AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "hash, 0",
        "time, 1970-01-01T00:00:00+00:00",
        "time, 1970-01-01",
        "date, 1970-01-01T00:00:00Z",
        "date, 1970-1-1",
        "language, DEU",
        "language, de",
    })
    void aValueInAnotherFormIsRefused(String form, String value) {
        Schema schema = ContractFiles.schema("values.schema.json#/$defs/" + form);

        assertFalse(ContractFiles.faults(schema, ContractFiles.json(quoted(value))).isEmpty());
    }

    /** In Python, "$" also fits before a line end. So the length refuses it too. */
    @ParameterizedTest
    @CsvSource({"id, 36", "key, 43", "hash, 64", "time, 20", "date, 10", "language, 3"})
    void eachPatternHasALength(String form, int length) throws IOException {
        JsonNode schema = ContractFiles.schemaText("values.schema.json").at("/$defs/" + form);

        assertEquals(length, schema.path("maxLength").asInt());
    }

    @ParameterizedTest
    @ValueSource(strings = {"TEST-\\n", "TEST-\\u001b[0m", "TEST-\\u202e", ""})
    void aNameWithOtherSignsIsRefused(String text) {
        Schema schema = ContractFiles.schema("result.schema.json#/$defs/shortText");

        assertFalse(ContractFiles.faults(schema, ContractFiles.json(quoted(text))).isEmpty());
    }

    /** What a broken or hostile sandbox can say about the size of a page. */
    @ParameterizedTest
    @ValueSource(strings = {"-1", "0", "100000001", "1E+999", "null", "\"1\"", "\"NaN\""})
    void aPageOfAScanWithoutAPossibleSizeIsRefused(String side) throws IOException {
        for (String field : List.of("width", "height")) {
            ObjectNode body = scanBody();
            ((ObjectNode) body.at("/pages/0")).set(field, ContractFiles.json(side));

            assertFalse(faultsOfScan(body).isEmpty(), field);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"NaN", "Infinity", "-Infinity"})
    void aValueThatIsNoNumberIsNoJson(String value) {
        assertThrows(JacksonException.class, () -> ContractFiles.json("[" + value + "]"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "0", "2147483648", "1.5", "null"})
    void aNumberOfPagesThatIsNoCountIsRefused(String count) throws IOException {
        ObjectNode body = scanBody();
        body.set("pageCount", ContractFiles.json(count));

        assertEquals(1, faultsOfScan(body).size());
    }

    @Test
    void theFieldsAreThoseOfTheSpecification() throws IOException {
        String spec = SpecTable.read(SPEC);
        List<List<String>> common = SpecTable.rows(spec, "### 10.1 Common fields", "| Field |");

        assertEquals(firstCells(common), fields("packet", "/properties"));
        assertEquals(
                codesOf(row(common, "limits").get(2)),
                fields("packet", "/$defs/limits/properties"));
        assertEquals(
                firstCells(SpecTable.rows(spec, "### 10.2 Inputs", "| Field |")),
                fields("packet", "/$defs/input/properties"));
        List<List<String>> works = SpecTable.rows(spec, "### 10.3 Work", "| Type |");
        assertEquals(codesOf(row(works, "SCAN").get(1)), fields("scan-work", "/properties"));
        assertEquals(codesOf(row(works, "OCR").get(1)), fields("ocr-work", "/properties"));
    }

    /** The signed fields of a source version are all in the bundle. */
    @Test
    void theFieldsOfTheCorpusBundleAreThoseOfTheSpecification() throws IOException {
        String spec = SpecTable.read("06-ai-analyst.md");
        List<List<String>> objects =
                SpecTable.rows(spec, "### 16.5 Release", "| Object of the bundle |");

        assertEquals(
                codesOf(row(objects, "bundle").get(1)), fields("corpus-bundle", "/properties"));
        assertEquals(
                codesOf(row(objects, "version").get(1)),
                fields("corpus-bundle", "/$defs/version/properties"));
        assertEquals(
                codesOf(row(objects, "passage").get(1)),
                fields("corpus-bundle", "/$defs/passage/properties"));
    }

    @Test
    void theFieldsOfTheResultAreThoseOfTheSpecification() throws IOException {
        String spec = SpecTable.read(SPEC);
        List<List<String>> bodies = SpecTable.rows(spec, "### 11.2 Body by type", "| Type |");

        assertEquals(
                firstCells(SpecTable.rows(spec, "### 11.1 Form", "| Common field |")),
                fields("result", "/properties"));
        assertEquals(codesOf(row(bodies, "SCAN").get(1)), fields("scan-result", "/properties"));
        assertEquals(codesOf(row(bodies, "OCR").get(1)), fields("ocr-result", "/properties"));
    }

    private static ObjectNode scanBody() throws IOException {
        return (ObjectNode) ContractFiles.sample("result-scan-good.json").get("body");
    }

    private static Set<String> faultsOfScan(JsonNode body) {
        return ContractFiles.faults(ContractFiles.schema("scan-result.schema.json"), body);
    }

    private static ObjectNode input(String kind) {
        ObjectNode input = (ObjectNode) ContractFiles.json("{\"number\": 1, \"sizeBytes\": 1}");
        input.put("kind", kind);
        if (kind.equals("CORPUS_RELEASE")) {
            return input.put("lock", "NONE").put("sha256", "0".repeat(64));
        }
        input.put("lock", "STREAM")
                .put("dataKey", KEY)
                .put("recordType", "stored_object")
                .put("recordId", ID)
                .put("part", "content")
                .put("recordVersion", 1)
                .put("formatVersion", 1);
        if (!kind.equals("UPLOAD")) {
            input.set("pages", ContractFiles.json("{\"firstPage\": 1, \"lastPage\": 1}"));
        }
        return input;
    }

    private static Set<String> faultsOfInput(JsonNode input) {
        return ContractFiles.faults(ContractFiles.schema("packet.schema.json#/$defs/input"), input);
    }

    private static String quoted(String text) {
        return '"' + text + '"';
    }

    private static Set<String> fields(String schema, String path) throws IOException {
        JsonNode properties = ContractFiles.schemaText(schema + ".schema.json").at(path);
        return new TreeSet<>(properties.propertyNames());
    }

    private static Set<String> codesOf(String cell) {
        return new TreeSet<>(SpecTable.codes(cell));
    }

    private static Set<String> firstCells(List<List<String>> rows) {
        Set<String> names = new TreeSet<>();
        rows.forEach(row -> names.addAll(SpecTable.codes(row.getFirst())));
        return names;
    }

    private static List<String> row(List<List<String>> rows, String name) {
        return rows.stream()
                .filter(row -> SpecTable.codes(row.getFirst()).contains(name))
                .findFirst()
                .orElseThrow();
    }
}
