package docvault.service.ops;

import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import io.quarkus.runtime.LaunchMode;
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
            new Feature("key-change", "2026-12-27", "No page shows the progress of a key change");

    /** Read by the daily work of the deletion. */
    public static final Feature DELETE_OBJECT_GARBAGE =
            new Feature("delete-object-garbage", "2026-12-27", "The conditions of R05 are open");

    /** POST /api/account/deletion. */
    public static final Feature ACCOUNT_DELETION =
            new Feature(
                    "account-deletion",
                    "2026-12-26",
                    "The steps that delete the account do not exist yet");

    /** POST /api/exports. */
    public static final Feature EXPORT =
            new Feature("export", "2027-01-01", "Nobody can load a part of an export yet");

    /**
     * The only list of flags. T-ARC-20 reads this class as text and fails when an entry is 90 days
     * old. The form of an entry is: new Feature("test-name", "1970-01-01", "What is not finished").
     */
    static final List<Feature> ALL =
            List.of(KEY_CHANGE, DELETE_OBJECT_GARBAGE, ACCOUNT_DELETION, EXPORT);

    /**
     * What these flags start cannot be ended yet: nobody can cancel a deletion that runs, and
     * nothing deletes the account. So no finished program starts with them. A test of Quarkus may
     * turn them on, and that opens nothing else. The pull request with the last step takes the flag
     * out of this list (artyomsv/scrivener#315), but not before the page can cancel a deletion.
     */
    private static final Set<Feature> ONLY_IN_TESTS = Set.of(ACCOUNT_DELETION);

    private static final String PREFIX = "docvault.features.";

    /** A value for one profile starts with its name, for example "%test.". */
    private static final Pattern PROFILE = Pattern.compile("^%[^.]+\\.");

    private final Config config;
    private final List<Feature> known;
    private final Set<Feature> onlyInTests;

    @Inject
    Features(Config config) {
        this(config, ALL, ONLY_IN_TESTS);
    }

    Features(Config config, List<Feature> known, Set<Feature> onlyInTests) {
        this.config = config;
        this.known = List.copyOf(known);
        this.onlyInTests = Set.copyOf(onlyInTests);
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
        check(LaunchMode.current());
    }

    /** The build fixes the mode of the finished program. No configuration changes it. */
    void check(LaunchMode mode) {
        Set<String> unknown = unknownNames();
        if (!unknown.isEmpty()) {
            throw refused(StartFault.FEATURE_UNKNOWN, "Not in the list of flags: " + unknown);
        }
        if (mode != LaunchMode.TEST && onlyInTests.stream().anyMatch(this::isOn)) {
            throw refused(StartFault.FEATURE_NOT_READY, "A flag is on that is only for tests");
        }
    }

    private static IllegalStateException refused(StartFault fault, String text) {
        SafeLog.error(
                LogEvent.START_REFUSED, null, new CodeField(CodeField.Name.FAILURE_CODE, fault));
        return new IllegalStateException(text);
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
