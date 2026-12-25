package docvault.service.web;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * One operation of the OpenAPI file that Quarkus made in the build.
 *
 * @param id the operation ID, or the method with the path when it has none
 * @param method for example GET
 * @param content the entry of the file
 * @param schemas all schemas of the file, by their names
 */
record ApiOperation(String id, String method, String path, JsonObject content, JsonObject schemas) {

    private static final String FILE = "META-INF/quarkus-generated-openapi-doc.JSON";
    private static final Pattern VARIABLE = Pattern.compile("\\{([A-Za-z]+)}");
    private static final Pattern NAME_OF_AN_ID = Pattern.compile("id|.*Ids?");

    /** All operations by their IDs, also those of the paths that only the tests have. */
    static Map<String, ApiOperation> all() throws IOException {
        JsonObject file;
        try (InputStream made =
                Thread.currentThread().getContextClassLoader().getResourceAsStream(FILE)) {
            file = new JsonObject(new String(made.readAllBytes(), StandardCharsets.UTF_8));
        }
        JsonObject schemas = file.getJsonObject("components").getJsonObject("schemas");
        Map<String, ApiOperation> operations = new TreeMap<>();
        for (String path : file.getJsonObject("paths").fieldNames()) {
            JsonObject methods = file.getJsonObject("paths").getJsonObject(path);
            for (String name : methods.fieldNames()) {
                JsonObject content = methods.getJsonObject(name);
                String method = name.toUpperCase(Locale.ROOT);
                String id = content.getString("operationId", method + " " + path);
                operations.put(id, new ApiOperation(id, method, path, content, schemas));
            }
        }
        return operations;
    }

    boolean isOfTheProduct() {
        return !path.startsWith("/api/test") && !path.startsWith("/api/TEST");
    }

    State needs() {
        return State.valueOf(content.getString("x-needs"));
    }

    /** The same operation, but its file claims another state. */
    ApiOperation claiming(State state) {
        JsonObject changed = content.copy().put("x-needs", state.name());
        return new ApiOperation(id, method, path, changed, schemas);
    }

    /** The names of the variables of the path. */
    List<String> variables() {
        return VARIABLE.matcher(path).results().map(found -> found.group(1)).toList();
    }

    static boolean isNameOfAnId(String name) {
        return NAME_OF_AN_ID.matcher(name).matches();
    }

    /** A field of the body holds an ID, also deep inside. */
    boolean takesAnId() {
        return schemasOf(content.getJsonObject("requestBody", new JsonObject()))
                .anyMatch(schema -> holdsAnId(schema, new HashSet<>()));
    }

    /** A good answer is a list, or it has the field "items" of a page. */
    boolean givesAList() {
        JsonObject answers = content.getJsonObject("responses");
        return answers.fieldNames().stream()
                .filter(status -> status.startsWith("2"))
                .flatMap(status -> schemasOf(answers.getJsonObject(status)))
                .map(this::resolved)
                .anyMatch(schema -> isAList(schema) || isAList(fields(schema).get("items")));
    }

    private static Stream<JsonObject> schemasOf(JsonObject message) {
        JsonObject types = message.getJsonObject("content", new JsonObject());
        return types.fieldNames().stream()
                .map(type -> types.getJsonObject(type).getJsonObject("schema", new JsonObject()));
    }

    private boolean holdsAnId(JsonObject given, Set<String> seen) {
        String name = given.getString("$ref", "");
        if (!name.isEmpty() && !seen.add(name)) {
            return false;
        }
        JsonObject schema = resolved(given);
        if ("uuid".equals(schema.getString("format"))) {
            return true;
        }
        Map<String, JsonObject> fields = fields(schema);
        return fields.keySet().stream().anyMatch(ApiOperation::isNameOfAnId)
                || Stream.concat(fields.values().stream(), inner(schema))
                        .anyMatch(field -> holdsAnId(field, seen));
    }

    /** The items of a list, the values of a map, and the parts of a joined schema. */
    private static Stream<JsonObject> inner(JsonObject schema) {
        Stream<Object> joined =
                Stream.of("allOf", "anyOf", "oneOf")
                        .flatMap(name -> schema.getJsonArray(name, new JsonArray()).stream());
        Stream<Object> single = Stream.of("items", "additionalProperties").map(schema::getValue);
        return Stream.concat(single, joined)
                .filter(JsonObject.class::isInstance)
                .map(JsonObject.class::cast);
    }

    private static Map<String, JsonObject> fields(JsonObject schema) {
        JsonObject properties = schema.getJsonObject("properties", new JsonObject());
        Map<String, JsonObject> fields = new TreeMap<>();
        properties.fieldNames().forEach(name -> fields.put(name, properties.getJsonObject(name)));
        return fields;
    }

    private static boolean isAList(JsonObject schema) {
        return schema != null && "array".equals(schema.getValue("type"));
    }

    private JsonObject resolved(JsonObject schema) {
        String name = schema.getString("$ref");
        return name == null
                ? schema
                : schemas.getJsonObject(name.substring(name.lastIndexOf('/') + 1));
    }
}
