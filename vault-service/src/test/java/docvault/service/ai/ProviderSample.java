package docvault.service.ai;

import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;
import io.smallrye.config.source.yaml.YamlConfigSource;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** The configuration of ai/providers.yml with changes. Its only provider is off. */
public final class ProviderSample {

    static final LocalDate TODAY = LocalDate.EPOCH;

    private static final String GROUP = "docvault.ai.";

    private final Map<String, String> values;

    private ProviderSample(Map<String, String> values) {
        this.values = values;
    }

    static ProviderSample off() {
        return of(sampleFile());
    }

    /** The provider test-provider, switched on and without a fault. */
    public static ProviderSample on() {
        return off().set("enabled", "true");
    }

    static ProviderSample of(String yaml) {
        return new ProviderSample(
                new HashMap<>(new YamlConfigSource("TEST-file", yaml).getProperties()));
    }

    private static String sampleFile() {
        try (InputStream file = ProviderSample.class.getResourceAsStream("/ai/providers.yml")) {
            return new String(file.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Changes the first provider. */
    ProviderSample set(String key, String value) {
        return set(0, key, value);
    }

    public ProviderSample set(int provider, String key, String value) {
        remove(provider, key);
        values.put(path(provider, key), value);
        return this;
    }

    /** Removes the value or the whole group from the first provider. */
    ProviderSample remove(String key) {
        return remove(0, key);
    }

    private ProviderSample remove(int provider, String key) {
        String path = path(provider, key);
        values.keySet()
                .removeIf(name ->
                        name.equals(path)
                                || name.startsWith(path + ".")
                                || name.startsWith(path + "["));
        return this;
    }

    /** Copies the first provider with its values of this moment. */
    public ProviderSample copyTo(int provider, String id) {
        String first = path(0, "");
        for (String name : List.copyOf(values.keySet())) {
            if (name.startsWith(first)) {
                values.put(path(provider, name.substring(first.length())), values.get(name));
            }
        }
        return set(provider, "id", id);
    }

    /** Copies the first model of the first provider. */
    ProviderSample copyModel(String name) {
        String first = path(0, "models[0]");
        for (String key : List.copyOf(values.keySet())) {
            if (key.startsWith(first)) {
                values.put(path(0, "models[1]") + key.substring(first.length()), values.get(key));
            }
        }
        return set("models[1].name", name);
    }

    ProviderSample choose(String id) {
        values.put(GROUP + "default-provider", id);
        return this;
    }

    private static String path(int provider, String key) {
        return GROUP + "providers[" + provider + "]." + key;
    }

    AiProviders load() {
        return new AiProviders(
                new AiSettings(
                        new SmallRyeConfigBuilder()
                                .withSources(new PropertiesConfigSource(values, "TEST-values", 100))
                                .build()),
                Duration.ofDays(90),
                TODAY);
    }

    /** The codes of the first day. */
    List<String> codes() {
        return load().notes(TODAY).stream().map(note -> note.fault().toString()).toList();
    }

    /** The same values as variables of the environment. */
    public Map<String, String> environment() {
        return values.entrySet().stream()
                .collect(
                        Collectors.toMap(
                                value ->
                                        value.getKey()
                                                .toUpperCase(Locale.ROOT)
                                                .replaceAll("[^A-Z0-9]", "_"),
                                Map.Entry::getValue));
    }
}
