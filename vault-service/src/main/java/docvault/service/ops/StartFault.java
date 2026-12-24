package docvault.service.ops;

import java.util.Locale;

/** Why the service does not start (docs/spec/09, section 13). */
public enum StartFault {
    COMMAND_UNKNOWN,
    FEATURE_UNKNOWN,
    ACCESS_LOG_REFUSED;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
