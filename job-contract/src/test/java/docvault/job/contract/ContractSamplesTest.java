package docvault.job.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.networknt.schema.Schema;
import docvault.arch.Covers;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** T-JOB-10: the samples of a packet and a result against the schemas. */
@Covers("NFR-24")
class ContractSamplesTest {

    /** Fields of the good samples that may be missing. */
    private static final Set<Place> OPTIONAL =
            Set.of(new Place("/inputs/0", "sha256"), new Place("/tool", "engine"));

    /** One field of a sample, with the path of the object that holds it. */
    private record Place(String object, String field) {}

    @ParameterizedTest
    @ValueSource(strings = {"packet", "result"})
    void theGoodSamplePasses(String kind) throws IOException {
        assertEquals(Set.of(), ContractFiles.faults(schema(kind), good(kind)));
    }

    /** Each bad sample has exactly one fault, so it is refused for the right reason. */
    @ParameterizedTest
    @CsvSource({
        "packet, unknown-field, additionalProperties, ''",
        "packet, unknown-field-inside, additionalProperties, /work",
        "packet, wrong-type, type, /attempt",
        "packet, no-job-id, required, ''",
        "packet, short-key, pattern, /inputs/0/dataKey",
        "packet, two-files, maxItems, /inputs",
        "result, unknown-field, additionalProperties, ''",
        "result, unknown-field-inside, additionalProperties, /body/pages/1",
        "result, wrong-type, type, /body/pageCount",
        "result, no-job-id, required, ''",
        "result, unknown-media-type, enum, /body/mediaType",
        "result, with-output, maxItems, /outputs",
    })
    void aBadSampleIsRefused(String kind, String name, String keyword, String place)
            throws IOException {
        JsonNode sample = ContractFiles.sample(kind + "-scan-" + name + ".json");

        assertEquals(
                Set.of(keyword + " " + place), ContractFiles.faults(schema(kind), sample), name);
    }

    @ParameterizedTest
    @ValueSource(strings = {"packet", "result"})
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
    @ValueSource(strings = {"packet", "result"})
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
    @ValueSource(strings = {"packet", "result"})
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
            ObjectNode changed = (ObjectNode) good(kind).deepCopy();
            changed.set("type", type);
            changed.set(content, ContractFiles.json("{\"unknown\": 1}"));

            assertTrue(
                    ContractFiles.faults(schema(kind), changed)
                            .contains("additionalProperties /" + content));
        }
    }

    /** The control: the walk through a sample goes into objects and lists. */
    @Test
    void theWalkFindsInnerFields() throws IOException {
        assertTrue(places("packet").contains(new Place("/inputs/0", "dataKey")));
        assertTrue(places("result").contains(new Place("/body/pages/1", "textLayer")));
    }

    private static boolean isJobType(String name) {
        return List.of(JobType.values()).stream().anyMatch(type -> type.name().equals(name));
    }

    private static Schema schema(String kind) {
        return ContractFiles.schema(kind + ".schema.json");
    }

    private static JsonNode good(String kind) throws IOException {
        return ContractFiles.sample(kind + "-scan-good.json");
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
