package docvault.service.storage;

import java.util.Locale;

/** Why the command "mark-storage" failed. A fault of S3 has its own name. */
enum MarkFault {
    COMMAND_NOT_VALID,
    STORAGE_CONFIG_NOT_VALID,
    DATABASE_CONFIG_NOT_VALID,
    DATABASE_REFUSED;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
