package docvault.job.contract;

import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.InputStream;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Loads the schemas from the class path, as a user of this module does, and the samples. */
final class ContractFiles {

    private static final String BASE = "https://docvault.invalid/contract/v1/";
    private static final JsonMapper JSON = JsonMapper.builder()
                    .enable(tools.jackson.core.json.JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)
                    .build();

    private static final SchemaRegistry SCHEMAS =
            SchemaRegistry.withDefaultDialect(
                    SpecificationVersion.DRAFT_2020_12,
                    registry ->
                            registry.schemaIdResolvers(
                                    ids -> ids.mapPrefix(BASE, "classpath:contract/v1/")));

    private ContractFiles() {}

    /** The place is a file name, or a file name with "#" and a path inside of the file. */
    static Schema schema(String place) {
        return SCHEMAS.getSchema(SchemaLocation.of(BASE + place));
    }

    static JsonNode schemaText(String file) throws IOException {
        return read("/contract/v1/" + file);
    }

    static JsonNode sample(String file) throws IOException {
        return read("/samples/" + file);
    }

    static JsonNode json(String text) {
        return JSON.readTree(text);
    }

    /** Keyword and place of each fault, for example "type /attempt". */
    static Set<String> faults(Schema schema, JsonNode value) {
        return schema.validate(value).stream()
                .map(error -> error.getKeyword() + " " + error.getInstanceLocation())
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static JsonNode read(String resource) throws IOException {
        try (InputStream file = ContractFiles.class.getResourceAsStream(resource)) {
            if (file == null) {
                throw new IOException("No file " + resource);
            }
            return JSON.readTree(file);
        }
    }
}
