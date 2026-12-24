package docvault.service.ops;

import java.util.Locale;

/** Why the service does not start (docs/spec/09, section 13). */
public enum StartFault {
    COMMAND_UNKNOWN,
    FEATURE_UNKNOWN,
    ACCESS_LOG_REFUSED,
    ORIGIN_NOT_VALID,
    PROXY_NOT_VALID,
    JAVA_OPTION_REFUSED,
    LOG_LEVEL_REFUSED,
    CORPUS_KEY_NOT_VALID,
    DATABASE_CONFIG_NOT_VALID,
    DATABASE_REFUSED,
    ROLE_TOO_STRONG,
    SCHEMA_MISMATCH,
    RLS_MISSING;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
