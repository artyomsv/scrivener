package docvault.service.db;

import java.util.Locale;

/** Why the command "migrate" failed (docs/spec/02, section 15). */
enum MigrateFault {
    MIGRATE_URL_NOT_VALID,
    MIGRATE_CA_MISSING,
    MIGRATE_PASSWORD_MISSING,
    DATABASE_REFUSED,
    MIGRATION_FAILED;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
