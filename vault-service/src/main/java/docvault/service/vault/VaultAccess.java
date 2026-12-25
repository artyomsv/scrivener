package docvault.service.vault;

/** What this browser has of the vault. */
enum VaultAccess {
    /** The vault is in SETUP, and no method was enrolled yet. So there is no vault key. */
    NO_KEY_YET,
    LOCKED,
    OPEN
}
