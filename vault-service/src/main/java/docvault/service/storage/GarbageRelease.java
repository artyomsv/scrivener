package docvault.service.storage;

/** The answer of the database when a person ends a stop of the deletion of files without a row. */
public enum GarbageRelease {
    RELEASED,
    /** A permission before a stop would switch the brake off. */
    NOT_STOPPED,
    /** The person permits more files than the last count found, so it is a typing error. */
    HIGHER_THAN_COUNT
}
