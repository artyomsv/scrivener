package docvault.service.ops;

import java.util.Locale;

/** Why the service does not start, or waits: SECOND_INSTANCE (docs/spec/09, section 13). */
public enum StartFault {
    COMMAND_UNKNOWN,
    FEATURE_UNKNOWN,
    FEATURE_NOT_READY,
    ACCESS_LOG_REFUSED,
    ORIGIN_NOT_VALID,
    PROXY_NOT_VALID,
    JAVA_OPTION_REFUSED,
    DISK_WRITABLE,
    SWAP_ACTIVE,
    CORE_DUMP_ACTIVE,
    LOG_LEVEL_REFUSED,
    DELETION_WAIT_NOT_VALID,
    LOGIN_ADDRESS_NOT_VALID,
    ACCOUNTS_SECRET_NOT_VALID,
    CORPUS_KEY_NOT_VALID,
    PACK_NOT_VALID,
    STORAGE_CONFIG_NOT_VALID,
    UPLOAD_LIMIT_NOT_VALID,
    DATABASE_CONFIG_NOT_VALID,
    DATABASE_REFUSED,
    ROLE_TOO_STRONG,
    SCHEMA_MISMATCH,
    RLS_MISSING,
    SECOND_INSTANCE;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
