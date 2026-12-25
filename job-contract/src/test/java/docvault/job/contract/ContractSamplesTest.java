package docvault.job.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.networknt.schema.Schema;

import docvault.arch.Covers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** T-JOB-10: the samples of packets, results and stored files against the schemas. */
@Covers({"FR-22", "FR-51", "NFR-24"})
class ContractSamplesTest {

    private static final String SAMPLES = "/samples/samples.csv";
    private static final String FROM_SANDBOX = "page-set.schema.json#/$defs/fromSandbox";

    /** Fields of the good samples that may be missing. */
    private static final Set<Place> OPTIONAL =
            Set.of(
                    new Place("/inputs/0", "sha256"),
                    new Place("/tool", "engine"),
                    new Place("/body/calculations/0", "roundTo"),
                    new Place("/body/calculations/0", "unit"),
                    new Place("/body/calculations/1", "unit"),
                    new Place("/body/calculations/1/operands/0", "unit"),
                    new Place("/body/calculations/2", "unit"),
                    new Place("/body/proposals/0", "documentId"),
                    new Place("/body/proposals/0", "valueId"),
                    new Place("/body/proposals/0", "newText"),
                    new Place("/body/proposals/0", "page"),
                    new Place("/body/proposals/1", "documentId"),
                    new Place("/body/proposals/1", "attribute"),
                    new Place("/body/proposals/1", "newText"),
                    new Place("/body/proposals/2", "field"),
                    new Place("/body/proposals/2", "amountFrom"),
                    new Place("/body/proposals/3", "title"),
                    new Place("/versions/0", "validToYear"),
                    new Place("/versions/0", "validFrom"),
                    new Place("/versions/0", "validTo"),
                    new Place("/versions/0", "needId"));

    /** Each kind has a good sample with all its objects. */
    static List<String> kinds() {
        return List.of(
                "packet-scan",
                "packet-ocr",
                "result-scan",
                "result-ocr",
                "result-agent",
                "page-set",
                "corpus-bundle");
    }

    /** One field of a sample, with the path of the object that holds it. */
    private record Place(String object, String field) {}

    /**
     * Each bad sample has exactly one fault, so it is refused for the right reason. The tests of
     * docproc read the same list.
     */
    @ParameterizedTest
    @CsvFileSource(resources = SAMPLES, numLinesToSkip = 1)
    void eachSampleGetsTheAnswerOfTheList(String schema, String sample, String fault)
            throws IOException {
        assertEquals(
                fault.isEmpty() ? Set.of() : Set.of(fault),
                ContractFiles.faults(ContractFiles.schema(schema), ContractFiles.sample(sample)));
    }

    @ParameterizedTest
    @MethodSource("kinds")
    void anUnknownFieldIsRefusedInEachObject(String kind) throws IOException {
        for (Place place : places(kind)) {
            JsonNode changed = good(kind).deepCopy();
            objectAt(changed, place).put("unknown", "TEST-");

            assertEquals(
                    Set.of("additionalProperties " + place.object()),
                    ContractFiles.faults(schema(kind), changed));
        }
    }

    @ParameterizedTest
    @MethodSource("kinds")
    void eachFieldHasOneType(String kind) throws IOException {
        for (Place place : places(kind)) {
            JsonNode changed = good(kind).deepCopy();
            ObjectNode object = objectAt(changed, place);
            boolean wasObject = object.get(place.field()).isObject();
            object.set(place.field(), ContractFiles.json(wasObject ? "[]" : "{}"));

            assertFalse(ContractFiles.faults(schema(kind), changed).isEmpty(), place.toString());
        }
    }

    @ParameterizedTest
    @MethodSource("kinds")
    void eachFieldIsRequired(String kind) throws IOException {
        for (Place place : places(kind)) {
            JsonNode changed = good(kind).deepCopy();
            objectAt(changed, place).remove(place.field());

            assertEquals(
                    OPTIONAL.contains(place),
                    ContractFiles.faults(schema(kind), changed).isEmpty(),
                    place.toString());
        }
    }

    /** Without its own file, the content of a type would be free. */
    @ParameterizedTest
    @CsvSource({"packet, work", "result, body"})
    void eachPermittedTypeLimitsItsContent(String kind, String content) throws IOException {
        JsonNode types =
                ContractFiles.schemaText(kind + ".schema.json").at("/properties/type/enum");
        assertFalse(types.isEmpty());
        for (JsonNode type : types) {
            assertTrue(isJobType(type.stringValue()), type.stringValue());
            ObjectNode changed = (ObjectNode) good(kind + "-scan").deepCopy();
            changed.set("type", type);
            changed.set(content, ContractFiles.json("{\"unknown\": 1}"));

            assertTrue(
                    ContractFiles.faults(schema(kind + "-scan"), changed)
                            .contains("additionalProperties /" + content));
        }
    }

    /** The control: the walk through a sample goes into objects and lists. */
    @Test
    void theWalkFindsInnerFields() throws IOException {
        assertTrue(places("packet-scan").contains(new Place("/inputs/0", "dataKey")));
        assertTrue(places("result-scan").contains(new Place("/body/pages/1", "textLayer")));
        assertTrue(
                places("result-agent")
                        .contains(new Place("/body/calculations/1/operands/0", "number")));
        assertTrue(places("page-set").contains(new Place("/pages/1/image", "output")));
    }

    private static boolean isJobType(String name) {
        return List.of(JobType.values()).stream().anyMatch(type -> type.name().equals(name));
    }

    private static Schema schema(String kind) {
        return ContractFiles.schema(
                switch (kind) {
                    case "page-set" -> FROM_SANDBOX;
                    case "corpus-bundle" -> "corpus-bundle.schema.json";
                    default -> kind.substring(0, kind.indexOf('-')) + ".schema.json";
                });
    }

    private static JsonNode good(String kind) throws IOException {
        return ContractFiles.sample(kind + "-good.json");
    }

    private static ObjectNode objectAt(JsonNode sample, Place place) {
        return (ObjectNode) sample.at(place.object());
    }

    private static List<Place> places(String kind) throws IOException {
        List<Place> places = new ArrayList<>();
        collect(good(kind), "", places);
        return places;
    }

    private static void collect(JsonNode node, String path, List<Place> places) {
        if (node.isObject()) {
            for (Map.Entry<String, JsonNode> field : node.properties()) {
                places.add(new Place(path, field.getKey()));
                collect(field.getValue(), path + "/" + field.getKey(), places);
            }
        }
        if (node.isArray()) {
            for (int index = 0; index < node.size(); index++) {
                collect(node.get(index), path + "/" + index, places);
            }
        }
    }
}
