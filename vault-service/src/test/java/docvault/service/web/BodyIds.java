package docvault.service.web;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Finds the fields of a request that hold an ID, also deep inside, and compares them with a body of
 * isolation.yaml. A field that this body leaves out would never be attacked.
 *
 * @param schemas all schemas of the OpenAPI file, by their names
 */
record BodyIds(JsonObject schemas) {

    /** Each field that needs an ID and has none in this value, for example "places[].placeId". */
    Set<String> open(JsonObject schema, String name, Object value) {
        return open(schema, name, value, Set.of());
    }

    /**
     * A field of the type UUID needs an ID of one of our records. Another field with such a name
     * can be a fixed word, for example "documentTypeId", so there each value is good.
     *
     * @param above the named schemas around this one. Without a value, one that holds itself ends
     */
    private Set<String> open(JsonObject given, String name, Object value, Set<String> above) {
        String reference = given.getString("$ref", "");
        if (value == null && above.contains(reference)) {
            return new TreeSet<>();
        }
        Set<String> seen = new HashSet<>(above);
        if (!reference.isEmpty()) {
            seen.add(reference);
        }
        JsonObject schema = resolved(given);
        Set<String> open = new TreeSet<>();
        if ("uuid".equals(schema.getString("format"))) {
            if (!(value instanceof String text && IsolationList.holdsAPlace(text))) {
                open.add(name);
            }
        } else if (value == null && isSimple(schema) && ApiOperation.isNameOfAnId(last(name))) {
            open.add(name);
        }
        Map<String, JsonObject> fields = fields(schema);
        Map<?, ?> values = value instanceof Map<?, ?> map ? map : Map.of();
        fields.forEach((field, type) -> {
            String inside = name.isEmpty() ? field : name + "." + field;
            open.addAll(open(type, inside, values.get(field), seen));
        });
        joined(schema).forEach(part -> open.addAll(open(part, name, value, seen)));
        if (schema.getValue("items") instanceof JsonObject type) {
            Collection<?> elements = value instanceof Collection<?> list ? list : List.of();
            open.addAll(openInAll(type, name + "[]", elements, seen));
        }
        if (schema.getValue("additionalProperties") instanceof JsonObject type) {
            Map<Object, Object> others = new TreeMap<>(values);
            others.keySet().removeAll(fields.keySet());
            open.addAll(openInAll(type, name + "[]", others.values(), seen));
        }
        return open;
    }

    /** One element with the ID is enough, because two elements can have different fields. */
    private Set<String> openInAll(
            JsonObject type, String name, Collection<?> elements, Set<String> seen) {
        List<Object> values = new ArrayList<>(elements);
        if (values.isEmpty()) {
            return open(type, name, null, seen);
        }
        Set<String> open = new TreeSet<>(open(type, name, values.getFirst(), seen));
        for (Object value : values) {
            open.retainAll(open(type, name, value, seen));
        }
        return open;
    }

    private static boolean isSimple(JsonObject schema) {
        return Stream.of("properties", "items", "additionalProperties", "allOf", "anyOf", "oneOf")
                .noneMatch(schema::containsKey);
    }

    /** "recordIds" for "places[].recordIds[]". */
    private static String last(String name) {
        return name.substring(name.lastIndexOf('.') + 1).replace("[]", "");
    }

    private static List<JsonObject> joined(JsonObject schema) {
        return Stream.of("allOf", "anyOf", "oneOf")
                .flatMap(name -> schema.getJsonArray(name, new JsonArray()).stream())
                .map(JsonObject.class::cast)
                .toList();
    }

    static Map<String, JsonObject> fields(JsonObject schema) {
        JsonObject properties = schema.getJsonObject("properties", new JsonObject());
        Map<String, JsonObject> fields = new TreeMap<>();
        properties.fieldNames().forEach(name -> fields.put(name, properties.getJsonObject(name)));
        return fields;
    }

    JsonObject resolved(JsonObject schema) {
        String name = schema.getString("$ref");
        return name == null
                ? schema
                : schemas.getJsonObject(name.substring(name.lastIndexOf('/') + 1));
    }
}
