package docvault.service.ops;

import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import io.quarkus.runtime.StartupEvent;
import io.smallrye.config.EnvConfigSource;
import jakarta.annotation.Priority;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.spi.ConfigSource;

/**
 * The flags docvault.features.name (docs/spec/09, section 12.1). A flag is off until the
 * configuration turns it on. It hides a function and never replaces a security check.
 */
@Singleton
public class Features {

    /** A new vault key for an ACTIVE vault, when a method takes the place of another one. */
    public static final Feature KEY_CHANGE =
            new Feature("key-change", "2026-12-27", "A key change starts, but nothing ends it");

    /** Read by the daily work of the deletion. */
    public static final Feature DELETE_OBJECT_GARBAGE =
            new Feature(
                    "delete-object-garbage",
                    "2026-12-27",
                    "Nobody has seen the numbers of a real bucket for some weeks yet");

    /**
     * The only list of flags. T-ARC-20 reads it as text and fails when an entry is 90 days old. The
     * form of an entry is: new Feature("test-name", "1970-01-01", "What is not finished").
     */
    static final List<Feature> ALL = List.of(KEY_CHANGE, DELETE_OBJECT_GARBAGE);

    private static final String PREFIX = "docvault.features.";

    /** A value for one profile starts with its name, for example "%test.". */
    private static final Pattern PROFILE = Pattern.compile("^%[^.]+\\.");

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

    /** For the UI, which hides the function of each other flag. */
    public List<String> namesOfThoseOn() {
        return known.stream().filter(this::isOn).map(Feature::name).toList();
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

    /**
     * A file writes docvault.features.a-b, the environment writes DOCVAULT_FEATURES_A_B. The source
     * of the environment also gives this name as docvault.features.a.b. In a file that spelling is
     * unknown, because isOn does not read it.
     */
    Set<String> unknownNames() {
        Set<String> unknown = new TreeSet<>();
        for (ConfigSource source : config.getConfigSources()) {
            boolean environment = source instanceof EnvConfigSource;
            source.getPropertyNames().stream()
                    .map(name -> PROFILE.matcher(name).replaceFirst(""))
                    .filter(name -> environmentForm(name).startsWith(environmentForm(PREFIX)))
                    .filter(name -> !isKnown(name, environment))
                    .forEach(unknown::add);
        }
        return unknown;
    }

    private boolean isKnown(String name, boolean environment) {
        for (Feature feature : known) {
            String flag = PREFIX + feature.name();
            if (flag.equals(name)
                    || (environment && environmentForm(flag).equals(environmentForm(name)))) {
                return true;
            }
        }
        return false;
    }

    static String environmentForm(String name) {
        return name.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "_");
    }
}
