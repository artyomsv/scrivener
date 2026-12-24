package docvault.service.ops;

import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import org.eclipse.microprofile.config.Config;

/**
 * The flags docvault.features.name (docs/spec/09, section 12.1). A flag is off until the
 * configuration turns it on. It hides a function and never replaces a security check.
 */
@Singleton
public class Features {

    /**
     * The only list of flags. T-ARC-20 reads it as text and fails when an entry is 90 days old. The
     * form of an entry is: new Feature("test-name", "1970-01-01", "What is not finished").
     */
    static final List<Feature> ALL = List.of();

    private static final String PREFIX = "docvault.features.";

    private final Config config;
    private final List<Feature> known;

    @Inject
    Features(Config config) {
        this(config, ALL);
    }

    Features(Config config, List<Feature> known) {
        this.config = config;
        this.known = List.copyOf(known);
    }

    public boolean isOn(Feature feature) {
        if (!known.contains(feature)) {
            throw new IllegalArgumentException(feature.name() + " is not in the list of flags");
        }
        return config.getOptionalValue(PREFIX + feature.name(), Boolean.class).orElse(false);
    }

    /** Runs before other observers, so a wrong name stops the start before any work. */
    void check(@Observes @Priority(1) StartupEvent event) {
        Set<String> unknown = unknownNames();
        if (!unknown.isEmpty()) {
            SafeLog.error(
                    LogEvent.START_REFUSED,
                    null,
                    new CodeField(CodeField.Name.FAILURE_CODE, StartFault.FEATURE_UNKNOWN));
            throw new IllegalStateException("Not in the list of flags: " + unknown);
        }
    }

    /** A file writes docvault.features.a-b, the environment writes DOCVAULT_FEATURES_A_B. */
    Set<String> unknownNames() {
        String prefix = environmentForm(PREFIX);
        Set<String> knownForms =
                known.stream()
                        .map(feature -> environmentForm(PREFIX + feature.name()))
                        .collect(Collectors.toSet());
        return StreamSupport.stream(config.getPropertyNames().spliterator(), false)
                .filter(name -> environmentForm(name).startsWith(prefix))
                .filter(name -> !knownForms.contains(environmentForm(name)))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static String environmentForm(String name) {
        return name.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "_");
    }
}
