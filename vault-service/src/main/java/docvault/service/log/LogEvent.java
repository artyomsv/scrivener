package docvault.service.log;

import java.util.Locale;

/** All events that this service can write. The log holds the name in lower case. */
public enum LogEvent {
    SERVICE_STARTED,
    START_REFUSED,
    MIGRATE_ENDED,
    MIGRATE_FAILED,
    RELEASE_FILE_REFUSED,
    REQUEST_ENDED,
    JOB_CLAIMED,
    JOB_ENDED,
    INTAKE_ENDED,
    SECURITY_ALARM;

    String code() {
        return name().toLowerCase(Locale.ROOT);
    }
}
