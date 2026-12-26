package docvault.service.ai;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/**
 * How long a provider keeps the text. There is no constant for "unknown", because such a provider
 * stays off.
 */
public enum RetentionClass {
    NONE,
    DAYS_30,
    BY_CONTRACT;

    /** The word of the configuration, the API and the consent. */
    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    static Optional<RetentionClass> of(String word) {
        return Arrays.stream(values()).filter(value -> value.toString().equals(word)).findFirst();
    }
}
