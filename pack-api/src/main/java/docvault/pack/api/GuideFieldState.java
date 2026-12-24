package docvault.pack.api;

/** The state of one line of the guide. READY needs that all its values count as checked. */
public enum GuideFieldState {
    EMPTY,
    NEEDS_CHECK,
    READY,
    IMPORT_IN_FORM,
    NOT_SUPPORTED
}
