package docvault.service.web;

import docvault.service.vault.CheckPurpose;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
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

    /** True when the request must name the login that it is for. */
    boolean needsTheLoginMark() {
        return content.getBoolean("x-login-mark", false);
    }

    /** The same operation, but its file claims that it looks at the mark of the login. */
    ApiOperation claimingTheLoginMark() {
        JsonObject changed = content.copy().put("x-login-mark", true);
        return new ApiOperation(id, method, path, changed, schemas);
    }

    /** True when the file names a fresh check of this purpose. */
    boolean canUse(CheckPurpose purpose) {
        return content.getJsonArray("x-fresh-check", new JsonArray()).contains(purpose.name());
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

    /** The fields of the body that need an ID and have none in this one. */
    Set<String> openIds(Map<String, Object> body) {
        Set<String> open = new TreeSet<>();
        schemasOf(content.getJsonObject("requestBody", new JsonObject()))
                .forEach(schema -> open.addAll(new BodyIds(schemas).open(schema, "", body)));
        return open;
    }

    /** The query parameters that are an ID. A good operation has none (docs/spec/03, section 1). */
    List<String> idsInTheQuery() {
        return content.getJsonArray("parameters", new JsonArray()).stream()
                .map(JsonObject.class::cast)
                .filter(parameter -> "query".equals(parameter.getString("in")))
                .filter(parameter -> {
                    JsonObject schema = parameter.getJsonObject("schema", new JsonObject());
                    String name = parameter.getString("name");
                    return !new BodyIds(schemas).open(schema, name, null).isEmpty();
                })
                .map(parameter -> parameter.getString("name"))
                .toList();
    }

    /** A good answer is a list, or it has the field "items" of a page. */
    boolean givesAList() {
        JsonObject answers = content.getJsonObject("responses");
        return answers.fieldNames().stream()
                .filter(status -> status.startsWith("2"))
                .flatMap(status -> schemasOf(answers.getJsonObject(status)))
                .map(new BodyIds(schemas)::resolved)
                .anyMatch(
                        schema -> isAList(schema) || isAList(BodyIds.fields(schema).get("items")));
    }

    private static Stream<JsonObject> schemasOf(JsonObject message) {
        JsonObject types = message.getJsonObject("content", new JsonObject());
        return types.fieldNames().stream()
                .map(type -> types.getJsonObject(type).getJsonObject("schema", new JsonObject()));
    }

    private static boolean isAList(JsonObject schema) {
        return schema != null && "array".equals(schema.getValue("type"));
    }
}
