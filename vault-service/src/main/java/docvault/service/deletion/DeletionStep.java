package docvault.service.deletion;

/**
 * The step that a deletion has reached (docs/spec/02, section 14). An account goes through all of
 * them in this order. An upload or a document goes from NEW to ROWS, OBJECTS and LISTED.
 */
public enum DeletionStep {
    NEW,
    LOCKED_OUT,
    KEYS,
    OBJECTS,
    ROWS,
    LOGIN,
    LISTED
}
