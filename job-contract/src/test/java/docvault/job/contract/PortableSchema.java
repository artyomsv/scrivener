package docvault.job.contract;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;

/**
 * The portable form of part 06, section 8.1. Each schema that goes to a provider has it, because at
 * least one provider refuses all else.
 */
final class PortableSchema {

    private static final Set<String> KEYWORDS =
            Set.of(
                    "type",
                    "enum",
                    "properties",
                    "required",
                    "items",
                    "additionalProperties",
                    "description");

    private static final Set<String> TYPES =
            Set.of("object", "array", "string", "integer", "number", "boolean");

    private PortableSchema() {}

    /** Place and reason of each fault, for example "/items unknown keyword oneOf". */
    static Set<String> faults(JsonNode schema) {
        Set<String> faults = new TreeSet<>();
        check(schema, "", faults);
        return faults;
    }

    private static void check(JsonNode schema, String place, Set<String> faults) {
        if (!schema.isObject()) {
            faults.add(place + " no object");
            return;
        }
        for (String keyword : schema.propertyNames()) {
            if (!KEYWORDS.contains(keyword)) {
                faults.add(place + " unknown keyword " + keyword);
            }
        }
        List<String> types = typesOf(schema.path("type"));
        if (!isPortable(types)) {
            faults.add(place + " type");
        }
        if (types.contains("null") && isWithoutNull(schema.path("enum"))) {
            faults.add(place + " enum");
        }
        if (types.contains("object")) {
            checkObject(schema, place, faults);
        }
        if (types.contains("array")) {
            check(schema.path("items"), place + "/items", faults);
        }
    }

    private static void checkObject(JsonNode schema, String place, Set<String> faults) {
        JsonNode more = schema.path("additionalProperties");
        if (!more.isBoolean() || more.booleanValue()) {
            faults.add(place + " additionalProperties");
        }
        JsonNode properties = schema.path("properties");
        Set<String> required =
                schema.path("required")
                        .valueStream()
                        .map(JsonNode::stringValue)
                        .collect(Collectors.toSet());
        if (!required.equals(Set.copyOf(properties.propertyNames()))) {
            faults.add(place + " required");
        }
        for (Map.Entry<String, JsonNode> property : properties.properties()) {
            check(property.getValue(), place + "/" + property.getKey(), faults);
        }
    }

    /** One type, or a type and "null" for "not given". */
    private static boolean isPortable(List<String> types) {
        return !types.isEmpty()
                && TYPES.contains(types.getFirst())
                && (types.size() == 1 || types.subList(1, types.size()).equals(List.of("null")));
    }

    /** A provider that follows the list would never permit "not given". */
    private static boolean isWithoutNull(JsonNode list) {
        return list.isArray() && list.valueStream().noneMatch(JsonNode::isNull);
    }

    private static List<String> typesOf(JsonNode type) {
        return type.isArray()
                ? type.valueStream().map(JsonNode::asString).toList()
                : List.of(type.asString(""));
    }
}
