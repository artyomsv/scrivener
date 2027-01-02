package docvault.service.deletion;

import java.util.Locale;

/**
 * Why the service does not delete by the delete list, or why the command "confirm-delete-list"
 * failed (docs/spec/02, section 14.3). A fault of S3 has its own name.
 */
enum DeleteListFault {
    /** No person has confirmed the list of this restored database. */
    NOT_CONFIRMED,

    /** The list is not the one that a person has seen. */
    LIST_CHANGED,

    /** No fault: the first reading of a long list needs some time. */
    LIST_IS_READ,

    /** No fault: the records are not gone yet. */
    DELETIONS_OPEN,

    KEY_UNKNOWN,
    TOO_MANY_FILES,
    ENTRY_TOO_LARGE,
    ENTRY_NOT_VALID,

    /** An entry names a kind of record that this build cannot delete. */
    TARGET_UNKNOWN,

    /** Those below come from the command. The daily look has only the last one of them. */
    NOT_RESTORED,

    COMMAND_NOT_VALID,
    STORAGE_CONFIG_NOT_VALID,
    DATABASE_CONFIG_NOT_VALID,
    DATABASE_REFUSED;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
