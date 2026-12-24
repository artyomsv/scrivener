package docvault.arch;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A part of a YAML file. A missing part is a node too, so a rule can always ask for the next one.
 */
record YamlNode(Object value) {

    private static final YamlNode MISSING = new YamlNode(null);

    static YamlNode read(String text) {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        return new YamlNode(new Yaml(new SafeConstructor(options)).load(text));
    }

    /** False for a missing part, and for a key without a value. */
    boolean exists() {
        return value != null;
    }

    boolean isMap() {
        return value instanceof Map<?, ?>;
    }

    YamlNode at(String key) {
        return entries().getOrDefault(key, MISSING);
    }

    /** The entries of a map in their order. Empty for all other nodes. */
    Map<String, YamlNode> entries() {
        Map<String, YamlNode> entries = new LinkedHashMap<>();
        if (value instanceof Map<?, ?> map) {
            map.forEach((key, part) -> entries.put(name(key), new YamlNode(part)));
        }
        return entries;
    }

    /** YAML 1.1 reads the key "on" of a workflow as the word "true". */
    private static String name(Object key) {
        return Boolean.TRUE.equals(key) ? "on" : String.valueOf(key);
    }

    /** The items of a list as texts. One single value counts as a list with one item. */
    List<String> items() {
        if (value instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return exists() && !isMap() ? List.of(text()) : List.of();
    }

    /** The value as text, or an empty text. */
    String text() {
        return exists() ? String.valueOf(value) : "";
    }

    /** All single values in this part, at any depth. */
    List<String> allTexts() {
        List<String> texts = new ArrayList<>();
        collect(value, texts);
        return List.copyOf(texts);
    }

    private static void collect(Object part, List<String> texts) {
        if (part instanceof Map<?, ?> map) {
            map.values().forEach(item -> collect(item, texts));
        } else if (part instanceof List<?> list) {
            list.forEach(item -> collect(item, texts));
        } else if (part != null) {
            texts.add(String.valueOf(part));
        }
    }
}
