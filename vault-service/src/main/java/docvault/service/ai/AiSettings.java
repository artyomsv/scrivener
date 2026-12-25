package docvault.service.ai;

import io.smallrye.config.SmallRyeConfig;
import java.util.List;
import org.eclipse.microprofile.config.Config;

/**
 * Reads the group docvault.ai (docs/spec/06, section 3.4). It decides nothing. It is no
 * ConfigMapping: that one stops the start for an empty list, an unknown key or a wrong number.
 */
final class AiSettings {

    private static final String PROVIDERS = "docvault.ai.providers";

    private final SmallRyeConfig config;

    AiSettings(Config config) {
        this.config = config.unwrap(SmallRyeConfig.class);
    }

    /** An empty text when there is none. */
    String defaultProvider() {
        return text("docvault.ai.default-provider");
    }

    List<ProviderEntry> providers() {
        return paths(PROVIDERS).stream().map(this::provider).toList();
    }

    private ProviderEntry provider(String path) {
        return new ProviderEntry(
                text(path + ".id"),
                text(path + ".name-key"),
                text(path + ".enabled"),
                text(path + ".country"),
                text(path + ".storage-country"),
                text(path + ".retention-class"),
                text(path + ".trains-on-data"),
                text(path + ".terms-checked-at"),
                text(path + ".adequacy-checked-at"),
                text(path + ".consent-text-version"),
                text(path + ".model-group"),
                paths(path + ".models").stream().map(this::model).toList());
    }

    private ModelEntry model(String path) {
        return new ModelEntry(
                text(path + ".name"),
                config.getOptionalValues(path + ".use", String.class).orElse(List.of()),
                text(path + ".context-tokens"),
                text(path + ".output-token-field"),
                text(path + ".max-output-tokens"),
                text(path + ".send-temperature"),
                text(path + ".answer-format"),
                text(path + ".images"),
                text(path + ".thinks"),
                text(path + ".chars-per-token"),
                new ModelEntry.Price(
                        text(path + ".price.input-micros-per-million"),
                        text(path + ".price.output-micros-per-million"),
                        text(path + ".price.source"),
                        text(path + ".price.observed-at")));
    }

    private List<String> paths(String list) {
        return config.getIndexedPropertiesIndexes(list).stream()
                .map(index -> list + "[" + index + "]")
                .toList();
    }

    private String text(String key) {
        return config.getOptionalValue(key, String.class).orElse("");
    }
}
