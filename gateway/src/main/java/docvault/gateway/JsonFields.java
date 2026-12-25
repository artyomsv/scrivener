package docvault.gateway;

import java.util.Map;
import java.util.Optional;

/** What was read from one JSON object, by the names of its fields. */
final class JsonFields {

    private final Map<String, Object> values;

    JsonFields(Map<String, Object> values) {
        this.values = Map.copyOf(values);
    }

    boolean has(String name) {
        return values.containsKey(name);
    }

    /** Empty also when the value has another type. */
    <T> Optional<T> optional(String name, Class<T> type) {
        return Optional.ofNullable(values.get(name)).filter(type::isInstance).map(type::cast);
    }

    <T> T required(String name, Class<T> type) throws AiRefusedException {
        return optional(name, type).orElseThrow(AiRefusedException::field);
    }
}
