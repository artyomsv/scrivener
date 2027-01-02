package docvault.service.vault;

/** What an unlock method can do that a restore brought back (docs/spec/01, section 6.2). */
public enum RestoredUse {
    /** Another method opens the vault, so this one opens nothing. */
    REFUSED,

    /** Each method of the vault counts as an old one. So all work, and the user must replace them. */
    PERMITTED
}
