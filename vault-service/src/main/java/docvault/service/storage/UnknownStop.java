package docvault.service.storage;

import java.util.Locale;

/** Why no file without a row may be deleted before a person has looked (docs/spec/02, 12.3). */
enum UnknownStop {
    /** More files without a row than a fault of single writes can leave. */
    TOO_MANY,

    /** Files without a row, and no complete file in the database: it looks like an empty one. */
    NO_ROWS,

    /** The database knows complete files, and the bucket has none of our form. */
    STORAGE_EMPTY,

    /** The list of the bucket or the question to the database broke, so nothing is counted. */
    LIST_FAILED;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
