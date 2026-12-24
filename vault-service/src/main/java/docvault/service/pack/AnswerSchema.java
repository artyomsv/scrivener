package docvault.service.pack;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The portable form of an answer schema (docs/spec/06, section 8.1): only words that each AI
 * provider takes. Each property is required, and null says "not given". Limits are checked later by
 * code, so a pattern or a length has no place here.
 */
final class AnswerSchema {

    private static final String NULL = "null";

    private static final Set<String> SIMPLE = Set.of("string", "integer", "number", "boolean");

    /** The words that a node may have besides "type" and "description". */
    private static final Map<String, Set<String>> WORDS =
            Map.of(
                    "object", Set.of("properties", "required", "additionalProperties"),
                    "array", Set.of("items"),
                    "string", Set.of("enum"));

    /** A key that is there twice, or text after the end, is a fault. */
    private static final JsonMapper JSON =
            JsonMapper.builder()
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .build();

    private AnswerSchema() {}

    /** The answer itself is always an object, never null. */
    static boolean isPortable(String json) {
        try {
            JsonNode root = JSON.readTree(json);
            return "object".equals(root.path("type").textValue()) && isNode(root);
        } catch (JsonProcessingException e) {
            return false;
        }
    }

    private static boolean isNode(JsonNode node) {
        List<String> types = types(node.path("type"));
        if (types.isEmpty() || !hasOnlyKnownWords(node, types.getFirst())) {
            return false;
        }
        return switch (types.getFirst()) {
            case "object" -> isObject(node);
            case "array" -> isNode(node.path("items"));
            default -> !node.has("enum") || isEnum(node.path("enum"), types.contains(NULL));
        };
    }

    /** One type, or one type and "null". Empty for each other form. */
    private static List<String> types(JsonNode type) {
        List<String> names = new ArrayList<>();
        if (type.isTextual()) {
            names.add(type.textValue());
        } else if (type.isArray() && type.size() == 2 && NULL.equals(type.path(1).textValue())) {
            names.add(type.path(0).textValue());
            names.add(NULL);
        }
        boolean known =
                !names.isEmpty()
                        && names.getFirst() != null
                        && (SIMPLE.contains(names.getFirst())
                                || WORDS.containsKey(names.getFirst()));
        return known ? names : List.of();
    }

    private static boolean hasOnlyKnownWords(JsonNode node, String type) {
        Set<String> permitted = new HashSet<>(WORDS.getOrDefault(type, Set.of()));
        permitted.add("type");
        permitted.add("description");
        return permitted.containsAll(names(node))
                && (!node.has("description") || node.path("description").isTextual());
    }

    private static boolean isObject(JsonNode node) {
        JsonNode properties = node.path("properties");
        JsonNode open = node.path("additionalProperties");
        return properties.isObject()
                && !properties.isEmpty()
                && open.isBoolean()
                && !open.booleanValue()
                && isEachRequired(node.path("required"), names(properties))
                && properties.properties().stream().allMatch(entry -> isNode(entry.getValue()));
    }

    private static boolean isEachRequired(JsonNode required, Set<String> names) {
        if (!required.isArray() || required.size() != names.size()) {
            return false;
        }
        Set<String> found = new HashSet<>();
        required.forEach(name -> found.add(name.textValue()));
        return found.equals(names);
    }

    /** A type with "null" lists null too. Else "not given" would be no valid answer. */
    private static boolean isEnum(JsonNode words, boolean nullable) {
        if (!words.isArray() || words.isEmpty()) {
            return false;
        }
        Set<JsonNode> different = new HashSet<>();
        for (JsonNode word : words) {
            if (!(word.isTextual() || (nullable && word.isNull())) || !different.add(word)) {
                return false;
            }
        }
        return !nullable || different.contains(NullNode.getInstance());
    }

    private static Set<String> names(JsonNode node) {
        Set<String> names = new HashSet<>();
        node.properties().forEach(entry -> names.add(entry.getKey()));
        return names;
    }
}
