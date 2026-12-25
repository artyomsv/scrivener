package docvault.service.log;

import java.util.Locale;

/** All events that this service can write. The log holds the name in lower case. */
public enum LogEvent {
    SERVICE_STARTED,
    START_REFUSED,

    /** Only in a test of Quarkus: an image would not start here. */
    START_WARNED,

    MIGRATE_ENDED,
    MIGRATE_FAILED,
    RELEASE_FILE_REFUSED,
    INSTANCE_LOCK_WAITS,
    INSTANCE_LOCK_TAKEN,
    INSTANCE_LOCK_LOST,
    REQUEST_ENDED,

    /** Only for a fault of our own, with the class of its cause. */
    REQUEST_FAILED,
    JOB_CLAIMED,
    JOB_ENDED,
    INTAKE_ENDED,
    SECURITY_ALARM,
    DATABASE_FAULT,
    AI_PROVIDER_OFF,
    AI_PROVIDER_WARNED,
    IDEMPOTENCY_PURGE_FAILED,

    /** A record of a library. Only LibraryLog writes it. */
    LIBRARY;

    String code() {
        return name().toLowerCase(Locale.ROOT);
    }
}
