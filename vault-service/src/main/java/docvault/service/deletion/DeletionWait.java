package docvault.service.deletion;

import io.quarkus.runtime.configuration.DurationConverter;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.Optional;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigValue;

/**
 * How long the deletion of an account waits when only a fresh login asks for it (docs/spec/01,
 * section 12.2). It reads the text itself: Quarkus would stop the start for a wrong one before our
 * start check can give its code.
 */
@Singleton
public class DeletionWait {

    static final String KEY = "docvault.retention.deletion-wait";

    // L07
    private static final Duration DEFAULT = Duration.ofDays(7);

    /** The person must have some time to see the deletion and to cancel it. */
    private static final Duration SHORTEST = Duration.ofDays(1);

    private final Config config;

    @Inject
    DeletionWait(Config config) {
        this.config = config;
    }

    /** For the start check. */
    public boolean isValid() {
        return read().isPresent();
    }

    Duration time() {
        return read().orElseThrow(() -> new IllegalStateException(KEY + " is not valid"));
    }

    /**
     * Only a missing value is the default. Empty for a text that is no time, and for a short one.
     */
    private Optional<Duration> read() {
        ConfigValue value = config.getConfigValue(KEY);
        if (value.getRawValue() == null) {
            return Optional.of(DEFAULT);
        }
        String text = value.getValue();
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(DurationConverter.parseDuration(text.strip()))
                    .filter(time -> time.compareTo(SHORTEST) >= 0);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
