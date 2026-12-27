package docvault.service.storage;

import java.util.Locale;

/** Why the command "mark-storage" failed. A fault of S3 has its own name. */
enum MarkFault {
    COMMAND_NOT_VALID,
    /** A bucket holds a file that was written for another one. */
    OTHER_FILES,
    STORAGE_CONFIG_NOT_VALID,
    DATABASE_CONFIG_NOT_VALID,
    DATABASE_REFUSED;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
