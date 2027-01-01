package docvault.job.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.networknt.schema.Schema;
import docvault.arch.Covers;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** T-JOB-10: the content of a page set, as part 05, section 6.4 describes it. */
@Covers({"FR-22", "NFR-24"})
class PageSetTest {

    private static final String SPEC = "05-documents-and-search.md";
    private static final String HEADING = "### 6.4 Page set content";

    private static final Schema STORED = ContractFiles.schema("page-set.schema.json");
    private static final Schema FROM_SANDBOX =
            ContractFiles.schema("page-set.schema.json#/$defs/fromSandbox");

    @Test
    void theSampleOfTheSpecificationIsTheStoredForm() throws IOException {
        JsonNode sample = sampleOfTheSpecification();

        assertEquals(Set.of(), ContractFiles.faults(STORED, sample));
        assertEquals(
                Set.of("not /pages/0/image", "required /pages/0/image"),
                ContractFiles.faults(FROM_SANDBOX, sample));
    }

    /** The service must put in the object IDs first. */
    @Test
    void theFormOfTheSandboxCannotBeStored() throws IOException {
        assertEquals(
                Set.of(
                        "not /pages/0/image",
                        "required /pages/0/image",
                        "not /pages/1/image",
                        "required /pages/1/image"),
                ContractFiles.faults(STORED, ContractFiles.sample("page-set-good.json")));
    }

    @Test
    void theKindsAreThoseOfTheSpecification() throws IOException {
        JsonNode schema = ContractFiles.schemaText("page-set.schema.json");

        assertEquals(codesInRow("source"), texts(schema.at("/$defs/page/properties/source/enum")));
        assertEquals(
                codesInRow("blocks").stream()
                        .filter(code -> code.matches("[A-Z]+"))
                        .collect(Collectors.toSet()),
                texts(schema.at("/$defs/block/properties/kind/enum")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\t", "\n", " ", "~", "\u00A0", "\u00AE", "\u00FC", "\u20AC", "\uFFFD"})
    void aPermittedCharacterPasses(String character) throws IOException {
        assertEquals(Set.of(), ContractFiles.faults(STORED, withText("TEST" + character)));
    }

    /** With these, Python and Java would count the places of the words in another way. */
    @ParameterizedTest
    @ValueSource(strings = {"\0", "\r", "\u001F", "\u007F", "\u0085", "\u00AD", "\uD83D\uDE00"})
    void anotherCharacterIsRefused(String character) throws IOException {
        assertFalse(ContractFiles.faults(STORED, withText("TEST" + character)).isEmpty());
    }

    /** Without the field, a reader could take a value of a page with a missing part as sure. */
    @Test
    void aPageAlwaysSaysIfItIsUnsure() throws IOException {
        JsonNode sample = sampleOfTheSpecification();
        ObjectNode page = (ObjectNode) sample.at("/pages/0");

        page.put("unsure", true);
        assertEquals(Set.of(), ContractFiles.faults(STORED, sample));
        page.remove("unsure");
        assertEquals(Set.of("required /pages/0"), ContractFiles.faults(STORED, sample));
    }

    @Test
    void aPageThatNobodyCanDrawIsNeverSure() throws IOException {
        JsonNode sample = sampleOfTheSpecification();
        ObjectNode page = (ObjectNode) sample.at("/pages/0");
        page.put("source", "NONE").put("drawn", false).put("text", "");
        page.putArray("words");
        page.putArray("blocks");

        assertEquals(Set.of("const /pages/0/unsure"), ContractFiles.faults(STORED, sample));
        page.put("unsure", true);
        assertEquals(Set.of(), ContractFiles.faults(STORED, sample));
    }

    private static JsonNode withText(String text) throws IOException {
        JsonNode sample = sampleOfTheSpecification();
        ((ObjectNode) sample.at("/pages/0")).put("text", text);
        return sample;
    }

    private static JsonNode sampleOfTheSpecification() throws IOException {
        String section = SpecTable.read(SPEC).split(HEADING + "\n", 2)[1];
        return ContractFiles.json(section.split("```json\n", 2)[1].split("```", 2)[0]);
    }

    private static Set<String> codesInRow(String field) throws IOException {
        List<List<String>> rows = SpecTable.rows(SpecTable.read(SPEC), HEADING, "| Field |");
        return rows.stream()
                .filter(row -> row.getFirst().equals("`" + field + "`"))
                .map(row -> new TreeSet<>(SpecTable.codes(row.get(1))))
                .findFirst()
                .orElseThrow();
    }

    private static Set<String> texts(JsonNode list) {
        Set<String> texts = new TreeSet<>();
        list.forEach(entry -> texts.add(entry.stringValue()));
        return texts;
    }
}
