package docvault.service.storage;

import java.util.Locale;

/**
 * Why no file without a row may be deleted (docs/spec/02, section 12.3). All but the last one wait
 * for a person.
 */
enum UnknownStop {
    /** More files without a row than a fault of single writes can leave. */
    TOO_MANY,

    /** Files without a row, and no complete file in the database: it looks like an empty one. */
    NO_ROWS,

    /** The database knows complete files, and the bucket has none of our form. */
    STORAGE_EMPTY,

    /** A file that had no row at the count has one now. So somebody changes the database. */
    ROW_CAME,

    /** An earlier stop, or a restore. No person has looked since then. */
    NOT_RELEASED,

    /**
     * The list of the bucket or the question to the database broke, so nothing is counted. The next
     * full count decides anew.
     */
    LIST_FAILED;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
