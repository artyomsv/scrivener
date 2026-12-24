package docvault.service.log;

import java.time.Duration;

/** A length of time in milliseconds. The time of the line itself comes from SafeLog. */
public record TimeField(Name name, Duration duration) implements Field {

    public enum Name {
        DURATION_MS("durationMs");

        private final String key;

        Name(String key) {
            this.key = key;
        }
    }

    @Override
    public String key() {
        return name.key;
    }

    @Override
    public Long value() {
        return duration.toMillis();
    }
}
