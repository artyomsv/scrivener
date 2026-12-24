package docvault.sandbox;

/** Why the waiting for a sandbox is over. */
public enum EndKind {
    EXITED,
    OUT_OF_MEMORY,
    TIME_OVER,
    STOPPED,
    LOST
}
