package docvault.service.vault;

/** Which vault sessions "lock" ends. */
public enum LockScope {
    /** The one of this browser. */
    THIS,

    /** Each one of this user. */
    ALL
}
